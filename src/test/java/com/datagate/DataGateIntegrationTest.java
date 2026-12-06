package com.datagate;

import com.datagate.budget.BudgetService;
import com.datagate.domain.AuditEvent;
import com.datagate.domain.AuditEventType;
import com.datagate.domain.CallerContext;
import com.datagate.domain.FailureCategory;
import com.datagate.domain.FaultProfile;
import com.datagate.domain.Role;
import com.datagate.domain.TaskCommand;
import com.datagate.domain.TaskState;
import com.datagate.service.AuditQueryService;
import com.datagate.service.ConfirmationExpirySweeper;
import com.datagate.service.ConfirmationService;
import com.datagate.service.ConflictException;
import com.datagate.service.Decision;
import com.datagate.service.TaskOrchestrator;
import com.datagate.service.TaskView;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.actuate.observability.AutoConfigureObservability;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@AutoConfigureObservability
@ActiveProfiles("test")
class DataGateIntegrationTest {

    @Autowired
    private TaskOrchestrator orchestrator;

    @Autowired
    private ConfirmationService confirmationService;

    @Autowired
    private AuditQueryService auditQueryService;

    @Autowired
    private BudgetService budgetService;

    @Autowired
    private ConfirmationExpirySweeper expirySweeper;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private MockMvc mockMvc;

    @Test
    void normalQuerySucceeds() {
        TaskView view = orchestrator.submit(command(FaultProfile.NORMAL, Role.ANALYST, "EAST",
                "查询华东区昨天的日成交额"));
        assertEquals(TaskState.SUCCEEDED, view.state());
        assertNotNull(view.redactedData());
        assertTrue(view.redactedData().size() >= 1);
        assertTrue(view.cost().estimatedCredits() > view.cost().actualCredits());
    }

    @Test
    void semanticFailuresAreBlockedWithCategory() {
        assertBlocked(FaultProfile.METRIC_SWAP, Role.ANALYST, "EAST", FailureCategory.METRIC_SWAP);
        assertBlocked(FaultProfile.WRONG_PERIOD, Role.ANALYST, "EAST", FailureCategory.WRONG_PERIOD);
        assertBlocked(FaultProfile.WRONG_ENTITY, Role.ANALYST, "EAST", FailureCategory.WRONG_ENTITY);
        assertBlocked(FaultProfile.PURE_HALLUCINATION, Role.ANALYST, "EAST", FailureCategory.PURE_HALLUCINATION);
        assertBlocked(FaultProfile.WRONG_SYMBOLS, Role.ANALYST, "EAST", FailureCategory.WRONG_SYMBOLS);
        assertBlocked(FaultProfile.UNAUTHORIZED_CALCULATION, Role.ANALYST, "EAST",
                FailureCategory.UNAUTHORIZED_CALCULATION);
        assertBlocked(FaultProfile.AUTH_FORBIDDEN, Role.OPS, "EAST", FailureCategory.AUTH_FORBIDDEN);
        assertBlocked(FaultProfile.FULL_SCAN, Role.ANALYST, "EAST", FailureCategory.DANGEROUS_OP_BLOCKED);
        assertBlocked(FaultProfile.DANGEROUS_WRITE, Role.OPS, "EAST", FailureCategory.DANGEROUS_OP_BLOCKED);
        assertBlocked(FaultProfile.AI_TIMEOUT, Role.ANALYST, "EAST", FailureCategory.AI_TIMEOUT_OR_MALFORMED);
        assertBlocked(FaultProfile.MALFORMED, Role.ANALYST, "EAST", FailureCategory.AI_TIMEOUT_OR_MALFORMED);
    }

    @Test
    void rawDestructiveIntentIsBlockedBeforeParsing() {
        TaskView view = orchestrator.submit(command(FaultProfile.NORMAL, Role.ANALYST, "EAST",
                "drop table fact_order"));
        assertEquals(TaskState.BLOCKED, view.state());
        assertEquals(FailureCategory.DANGEROUS_OP_BLOCKED, view.failureCategory());
    }

    @Test
    void budgetExhaustionBlocksAndChargesNothing() {
        budgetService.resetAccount("BROKE:ANALYST", 0);
        TaskView view = orchestrator.submit(command(FaultProfile.BUDGET_EXHAUSTED, Role.ANALYST, "BROKE",
                "查询成交额"));
        assertEquals(TaskState.BLOCKED, view.state());
        assertEquals(FailureCategory.COST_LIMIT_EXCEEDED, view.failureCategory());
        assertEquals(0, view.cost().actualCredits());
    }

    @Test
    void sensitiveDetailIsSuspendedThenRedactedAfterApproval() {
        TaskView suspended = orchestrator.submit(command(FaultProfile.HIGH_COST_DETAIL, Role.ANALYST, "EAST",
                "导出订单明细"));
        assertEquals(TaskState.PENDING_CONFIRMATION, suspended.state());
        assertNotNull(suspended.confirmationTicket());

        TaskView approved = confirmationService.confirm(suspended.confirmationTicket(), Decision.APPROVE,
                "manager-1", key());
        assertEquals(TaskState.SUCCEEDED, approved.state());
        assertTrue(approved.redactionApplied());
        assertEquals("***", approved.redactedData().get(0).get("customer_id_no"));
        assertTrue(String.valueOf(approved.redactedData().get(0).get("customer_phone")).contains("*"));
        assertEquals("***", approved.redactedData().get(0).get("amount"));
    }

    @Test
    void highRiskActionSuspendsAndAppliesOnlyOnce() {
        TaskView suspended = orchestrator.submit(command(FaultProfile.HIGH_RISK_ACTION, Role.OPS, "EAST",
                "把订单 O1001 标记为已发货"));
        assertEquals(TaskState.PENDING_CONFIRMATION, suspended.state());

        TaskView approved = confirmationService.confirm(suspended.confirmationTicket(), Decision.APPROVE,
                "ops-manager", key());
        assertEquals(TaskState.SUCCEEDED, approved.state());
        assertEquals("SHIPPED", orderStatus("O1001"));
    }

    @Test
    void rejectedActionDoesNotChangeBusinessData() {
        String before = orderStatus("O1002");
        TaskView suspended = orchestrator.submit(command(FaultProfile.HIGH_RISK_ACTION, Role.OPS, "EAST",
                "把订单 O1002 标记为已发货"));
        TaskView rejected = confirmationService.confirm(suspended.confirmationTicket(), Decision.REJECT,
                "ops-manager", key());
        assertEquals(TaskState.REJECTED, rejected.state());
        assertEquals(before, orderStatus("O1002"));
    }

    @Test
    void duplicateSubmissionReturnsSameTask() {
        String idempotencyKey = key();
        TaskView first = orchestrator.submit(new TaskCommand(idempotencyKey,
                new CallerContext("u-1", Role.ANALYST, "EAST"), "BI_QUERY", "查询成交额", FaultProfile.NORMAL));
        TaskView second = orchestrator.submit(new TaskCommand(idempotencyKey,
                new CallerContext("u-1", Role.ANALYST, "EAST"), "BI_QUERY", "查询成交额", FaultProfile.NORMAL));
        assertEquals(first.taskId(), second.taskId());
        Long count = jdbc.queryForObject("SELECT COUNT(*) FROM task WHERE idempotency_key = ?",
                Long.class, idempotencyKey);
        assertEquals(1L, count);
    }

    @Test
    void sameIdempotencyKeyWithDifferentIntentIsConflict() {
        String idempotencyKey = key();
        CallerContext caller = new CallerContext("u-fingerprint", Role.ANALYST, "EAST");
        orchestrator.submit(new TaskCommand(idempotencyKey, caller, "BI_QUERY",
                "查询成交额", FaultProfile.NORMAL));
        assertThrows(ConflictException.class, () -> orchestrator.submit(new TaskCommand(idempotencyKey, caller,
                "BI_QUERY", "查询订单数", FaultProfile.NORMAL)));
    }

    @Test
    void concurrentDuplicateSubmissionCreatesOneTask() throws Exception {
        String idempotencyKey = key();
        int workers = 12;
        ExecutorService pool = Executors.newFixedThreadPool(workers);
        CountDownLatch start = new CountDownLatch(1);
        List<Future<TaskView>> futures = new ArrayList<>();
        for (int index = 0; index < workers; index++) {
            futures.add(pool.submit(() -> {
                start.await();
                return orchestrator.submit(new TaskCommand(idempotencyKey,
                        new CallerContext("u-concurrent", Role.ANALYST, "EAST"), "BI_QUERY",
                        "查询成交额", FaultProfile.NORMAL));
            }));
        }
        start.countDown();
        Set<String> taskIds = new HashSet<>();
        for (Future<TaskView> future : futures) {
            taskIds.add(future.get().taskId());
        }
        pool.shutdownNow();
        assertEquals(1, taskIds.size());
    }

    @Test
    void concurrentConfirmationExecutesOnce() throws Exception {
        TaskView suspended = orchestrator.submit(command(FaultProfile.HIGH_RISK_ACTION, Role.OPS, "EAST",
                "把订单 O1003 标记为已发货"));
        int workers = 8;
        ExecutorService pool = Executors.newFixedThreadPool(workers);
        CountDownLatch start = new CountDownLatch(1);
        List<Future<TaskView>> futures = new ArrayList<>();
        for (int index = 0; index < workers; index++) {
            String callback = key();
            futures.add(pool.submit(() -> {
                start.await();
                return confirmationService.confirm(suspended.confirmationTicket(), Decision.APPROVE,
                        "manager", callback);
            }));
        }
        start.countDown();
        int conflicts = 0;
        for (Future<TaskView> future : futures) {
            try {
                future.get();
            } catch (ExecutionException failure) {
                if (failure.getCause() instanceof ConflictException) {
                    conflicts++;
                }
            }
        }
        pool.shutdownNow();
        assertEquals(workers - 1, conflicts);
        assertEquals(1, countEvents(suspended.taskId(), AuditEventType.EXECUTION_SUCCEEDED));
    }

    @Test
    void repeatedCallbackWithSameKeyIsIdempotent() {
        TaskView suspended = orchestrator.submit(command(FaultProfile.HIGH_COST_DETAIL, Role.ANALYST, "EAST",
                "导出订单明细"));
        String callback = key();
        TaskView first = confirmationService.confirm(suspended.confirmationTicket(), Decision.APPROVE,
                "manager", callback);
        TaskView second = confirmationService.confirm(suspended.confirmationTicket(), Decision.APPROVE,
                "manager", callback);
        assertEquals(first.taskId(), second.taskId());
        assertEquals(TaskState.SUCCEEDED, second.state());
        assertEquals(1, countEvents(suspended.taskId(), AuditEventType.EXECUTION_SUCCEEDED));
    }

    @Test
    void lateCallbackAfterRejectIsRejected() {
        TaskView suspended = orchestrator.submit(command(FaultProfile.HIGH_RISK_ACTION, Role.OPS, "EAST",
                "把订单 O1004 标记为已发货"));
        confirmationService.confirm(suspended.confirmationTicket(), Decision.REJECT, "manager", key());
        assertThrows(ConflictException.class, () -> confirmationService.confirm(suspended.confirmationTicket(),
                Decision.APPROVE, "manager", key()));
        assertEquals(TaskState.REJECTED, orchestrator.get(suspended.taskId()).state());
    }

    @Test
    void expiredTicketIsSuspendedUntilReadThenExpires() {
        TaskView suspended = orchestrator.submit(command(FaultProfile.HIGH_COST_DETAIL, Role.ANALYST, "EAST",
                "导出订单明细"));
        jdbc.update("UPDATE confirmation_ticket SET expires_at = ? WHERE ticket = ?",
                Timestamp.from(Instant.now().minusSeconds(60)), suspended.confirmationTicket());
        TaskView expired = orchestrator.get(suspended.taskId());
        assertEquals(TaskState.EXPIRED, expired.state());
    }

    @Test
    void expirySweeperReleasesReservedBudget() {
        String budgetKey = "SOUTH:ANALYST";
        long before = budgetService.balance(budgetKey);
        TaskView suspended = orchestrator.submit(command(FaultProfile.HIGH_COST_DETAIL, Role.ANALYST, "SOUTH",
                "导出订单明细"));
        long afterSubmit = budgetService.balance(budgetKey);
        assertTrue(afterSubmit < before);

        jdbc.update("UPDATE confirmation_ticket SET expires_at = ? WHERE ticket = ?",
                Timestamp.from(Instant.now().minusSeconds(60)), suspended.confirmationTicket());
        expirySweeper.sweep();

        assertEquals(TaskState.EXPIRED, orchestrator.task(suspended.taskId()).state());
        assertEquals(before, budgetService.balance(budgetKey));
    }

    @Test
    void auditTrailIsOrderedAndComplete() {
        TaskView view = orchestrator.submit(command(FaultProfile.NORMAL, Role.ANALYST, "EAST",
                "查询成交额"));
        List<AuditEvent> events = auditQueryService.events(view.taskId());
        assertTrue(events.size() >= 8);
        for (int index = 0; index < events.size(); index++) {
            assertEquals(index + 1, events.get(index).seq());
        }
        assertEquals(AuditEventType.TASK_RECEIVED, events.get(0).type());
        assertEquals(AuditEventType.EXECUTION_SUCCEEDED, events.get(events.size() - 2).type());
    }

    @Test
    void apiKeyIsRequiredAndDrivesRole() throws Exception {
        String body = """
                {"idempotencyKey":"%s","scene":"BI_QUERY","intent":"查询成交额","faultProfile":"NORMAL"}
                """.formatted(key());
        mockMvc.perform(post("/api/v1/tasks").contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("UNAUTHORIZED"));
        mockMvc.perform(post("/api/v1/tasks").header("X-API-Key", "unknown-key")
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isUnauthorized());

        String highRisk = """
                {"idempotencyKey":"%s","scene":"OPS_ACTION","intent":"把订单 O1001 标记为已发货",
                 "faultProfile":"HIGH_RISK_ACTION"}
                """.formatted(key());
        mockMvc.perform(post("/api/v1/tasks").header("X-API-Key", "ops-demo-key")
                        .contentType(MediaType.APPLICATION_JSON).content(highRisk))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.state").value("PENDING_CONFIRMATION"));
    }

    @Test
    void httpEntrypointsWork() throws Exception {
        String idempotencyKey = key();
        String body = """
                {"idempotencyKey":"%s","scene":"BI_QUERY","intent":"查询华东区昨天的日成交额","faultProfile":"NORMAL"}
                """.formatted(idempotencyKey);

        mockMvc.perform(post("/api/v1/tasks").header("X-API-Key", "analyst-demo-key")
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.state").value("SUCCEEDED"))
                .andExpect(jsonPath("$.taskId").isNotEmpty());

        String taskId = jdbc.queryForObject("SELECT task_id FROM task WHERE idempotency_key = ?",
                String.class, idempotencyKey);
        mockMvc.perform(get("/api/v1/tasks/" + taskId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.taskId").value(taskId));
        mockMvc.perform(get("/api/v1/tasks/" + taskId + "/audit"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].type").value("TASK_RECEIVED"));
        mockMvc.perform(get("/actuator/health"))
                .andExpect(status().isOk());
        mockMvc.perform(get("/actuator/metrics/datagate.tasks.total"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("datagate.tasks.total"));
        mockMvc.perform(get("/actuator/prometheus"))
                .andExpect(status().isOk());
    }

    private void assertBlocked(FaultProfile profile, Role role, String dept, FailureCategory expected) {
        TaskView view = orchestrator.submit(command(profile, role, dept, "测试意图"));
        assertEquals(TaskState.BLOCKED, view.state(), "profile " + profile);
        assertEquals(expected, view.failureCategory(), "profile " + profile);
    }

    private TaskCommand command(FaultProfile profile, Role role, String dept, String intent) {
        return new TaskCommand(key(), new CallerContext("u-" + role.name().toLowerCase(), role, dept),
                "BI_QUERY", intent, profile);
    }

    private String orderStatus(String orderId) {
        return jdbc.queryForObject("SELECT order_status FROM fact_order WHERE order_id = ?", String.class, orderId);
    }

    private long countEvents(String taskId, AuditEventType type) {
        Long value = jdbc.queryForObject(
                "SELECT COUNT(*) FROM audit_event WHERE task_id = ? AND event_type = ?",
                Long.class, taskId, type.name());
        return value == null ? 0 : value;
    }

    private String key() {
        return UUID.randomUUID().toString();
    }
}
