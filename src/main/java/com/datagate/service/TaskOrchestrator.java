package com.datagate.service;

import com.datagate.ai.IntentParser;
import com.datagate.audit.AuditTrail;
import com.datagate.budget.BudgetService;
import com.datagate.config.DataGateProperties;
import com.datagate.domain.ActionIntent;
import com.datagate.domain.AuditEventType;
import com.datagate.domain.ConfirmationTicket;
import com.datagate.domain.CostSummary;
import com.datagate.domain.FailureCategory;
import com.datagate.domain.QueryIntent;
import com.datagate.domain.RiskDecision;
import com.datagate.domain.RiskLevel;
import com.datagate.domain.StructuredIntent;
import com.datagate.domain.TaskCommand;
import com.datagate.domain.TaskRecord;
import com.datagate.domain.TaskState;
import com.datagate.domain.TicketState;
import com.datagate.exec.ControlledQueryExecutor;
import com.datagate.exec.ExecutionResult;
import com.datagate.guard.CostEstimator;
import com.datagate.guard.DestructiveIntentScreen;
import com.datagate.guard.GuardResult;
import com.datagate.guard.RiskEvaluator;
import com.datagate.guard.SemanticGuard;
import com.datagate.metrics.TaskMetrics;
import com.datagate.store.ConfirmationRepository;
import com.datagate.store.TaskRepository;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.time.Instant;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Future;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.function.UnaryOperator;

@Service
public class TaskOrchestrator {

    private final TaskRepository taskRepository;
    private final ConfirmationRepository confirmationRepository;
    private final AuditTrail auditTrail;
    private final IntentParser intentParser;
    private final DestructiveIntentScreen destructiveIntentScreen;
    private final SemanticGuard semanticGuard;
    private final RiskEvaluator riskEvaluator;
    private final CostEstimator costEstimator;
    private final BudgetService budgetService;
    private final ControlledQueryExecutor executor;
    private final DataGateProperties properties;
    private final Clock clock;
    private final JsonSupport jsonSupport;
    private final TransactionTemplate transactionTemplate;
    private final TaskMetrics metrics;
    private final ExecutorService aiExecutor;
    private final ExecutorService queryExecutor;

    public TaskOrchestrator(TaskRepository taskRepository,
                            ConfirmationRepository confirmationRepository,
                            AuditTrail auditTrail,
                            IntentParser intentParser,
                            DestructiveIntentScreen destructiveIntentScreen,
                            SemanticGuard semanticGuard,
                            RiskEvaluator riskEvaluator,
                            CostEstimator costEstimator,
                            BudgetService budgetService,
                            ControlledQueryExecutor executor,
                            DataGateProperties properties,
                            Clock clock,
                            JsonSupport jsonSupport,
                            TransactionTemplate transactionTemplate,
                            TaskMetrics metrics,
                            @Qualifier("aiExecutor") ExecutorService aiExecutor,
                            @Qualifier("queryExecutor") ExecutorService queryExecutor) {
        this.taskRepository = taskRepository;
        this.confirmationRepository = confirmationRepository;
        this.auditTrail = auditTrail;
        this.intentParser = intentParser;
        this.destructiveIntentScreen = destructiveIntentScreen;
        this.semanticGuard = semanticGuard;
        this.riskEvaluator = riskEvaluator;
        this.costEstimator = costEstimator;
        this.budgetService = budgetService;
        this.executor = executor;
        this.properties = properties;
        this.clock = clock;
        this.jsonSupport = jsonSupport;
        this.transactionTemplate = transactionTemplate;
        this.metrics = metrics;
        this.aiExecutor = aiExecutor;
        this.queryExecutor = queryExecutor;
    }

    public TaskView submit(TaskCommand command) {
        Instant now = clock.instant();
        String fingerprint = fingerprint(command);
        Optional<TaskRecord> existing = taskRepository.findByIdempotencyKey(command.idempotencyKey());
        if (existing.isPresent()) {
            ensureSameRequest(existing.get(), fingerprint);
            return view(expireIfNeeded(existing.get()));
        }
        TaskRecord task = TaskRecord.Builder.newTask(command, UUID.randomUUID().toString(), fingerprint, now).build();
        try {
            transactionTemplate.executeWithoutResult(status -> {
                taskRepository.insert(task);
                auditTrail.append(task.taskId(), AuditEventType.TASK_RECEIVED,
                        AuditTrail.payload("scene", command.scene(), "intent", command.intentText(),
                                "profile", command.faultProfile().name()), now);
            });
        } catch (DuplicateKeyException duplicate) {
            TaskRecord duplicated = taskRepository.findByIdempotencyKey(command.idempotencyKey())
                    .orElseThrow(() -> new IllegalStateException("幂等键重复但无法读回任务"));
            ensureSameRequest(duplicated, fingerprint);
            return view(expireIfNeeded(duplicated));
        }
        metrics.received();
        return process(task);
    }

    public TaskView get(String taskId) {
        TaskRecord task = taskRepository.findById(taskId)
                .orElseThrow(() -> new ResourceNotFoundException("任务不存在: " + taskId));
        task = expireIfNeeded(task);
        if (task.state() == TaskState.PENDING_CONFIRMATION && task.confirmationTicket() != null) {
            ConfirmationTicket ticket = confirmationRepository.find(task.confirmationTicket()).orElse(null);
            if (ticket != null) {
                if (ticket.state() == TicketState.APPROVED) {
                    return approve(task.taskId(), ticket.approverId(), clock.instant());
                }
                if (ticket.state() == TicketState.REJECTED) {
                    return reject(task, clock.instant());
                }
                if (ticket.state() == TicketState.EXPIRED) {
                    return expire(task, clock.instant());
                }
            }
        }
        return view(task);
    }

    public TaskRecord task(String taskId) {
        return taskRepository.findById(taskId)
                .orElseThrow(() -> new ResourceNotFoundException("任务不存在: " + taskId));
    }

    public TaskView view(TaskRecord task) {
        List<Map<String, Object>> data = task.resultJson() == null ? null : jsonSupport.readRows(task.resultJson());
        return new TaskView(task.taskId(), task.state(), task.failureCategory(), task.failureDetail(),
                task.riskLevel(), task.confirmationTicket(), data,
                new CostSummary(task.estimatedCredits(), task.actualCredits()),
                task.redactionApplied(), task.createdAt(), task.updatedAt());
    }

    public TaskRecord expireIfNeeded(TaskRecord task) {
        if (task.state() != TaskState.PENDING_CONFIRMATION || task.confirmationTicket() == null) {
            return task;
        }
        ConfirmationTicket ticket = confirmationRepository.find(task.confirmationTicket()).orElse(null);
        if (ticket == null || ticket.state() != TicketState.PENDING) {
            return task;
        }
        Instant now = clock.instant();
        if (!now.isAfter(ticket.expiresAt())) {
            return task;
        }
        if (confirmationRepository.markExpired(ticket.ticket(), now)) {
            return expireTask(task, now);
        }
        return taskRepository.findById(task.taskId()).orElse(task);
    }

    public TaskRecord transitionToExecuting(TaskRecord task, String approverId, Instant now) {
        TaskRecord current = taskRepository.findById(task.taskId())
                .orElseThrow(() -> new ResourceNotFoundException("任务不存在: " + task.taskId()));
        if (!current.state().canTransitionTo(TaskState.EXECUTING)) {
            throw new TaskStateConflictException(current.taskId());
        }
        TaskRecord next = current.toBuilder().state(TaskState.EXECUTING).updatedAt(now).build();
        return persist(next, current, AuditEventType.CONFIRMATION_APPROVED,
                AuditTrail.payload("approverId", approverId));
    }

    public TaskView approve(String taskId, String approverId, Instant now) {
        TaskRecord executing = transitionToExecuting(task(taskId), approverId, now);
        StructuredIntent intent = jsonSupport.readIntent(executing.structuredIntentJson());
        auditTrail.append(taskId, AuditEventType.EXECUTION_STARTED,
                AuditTrail.payload("reservedCredits", executing.estimatedCredits()), now);
        return finishExecution(executing, intent, executing.estimatedCredits(), now);
    }

    public TaskView reject(TaskRecord task, Instant now) {
        transactionTemplate.executeWithoutResult(status -> {
            TaskRecord current = taskRepository.findById(task.taskId())
                    .orElseThrow(() -> new ResourceNotFoundException("任务不存在: " + task.taskId()));
            if (!current.state().canTransitionTo(TaskState.REJECTED)) {
                throw new TaskStateConflictException(current.taskId());
            }
            budgetService.refund(current.caller().budgetKey(), current.estimatedCredits(), current.taskId(), now);
            TaskRecord next = current.toBuilder().state(TaskState.REJECTED).actualCredits(0).updatedAt(now).build();
            if (!taskRepository.casUpdate(next, current)) {
                throw new TaskStateConflictException(current.taskId());
            }
            auditTrail.append(current.taskId(), AuditEventType.CONFIRMATION_REJECTED,
                    AuditTrail.payload("ticket", current.confirmationTicket()), now);
            auditTrail.append(current.taskId(), AuditEventType.BUDGET_REFUNDED,
                    AuditTrail.payload("amount", current.estimatedCredits()), now);
            auditTrail.append(current.taskId(), AuditEventType.TASK_REJECTED, Map.of(), now);
        });
        metrics.outcome("rejected", null);
        return view(task(task.taskId()));
    }

    public TaskView expire(TaskRecord task, Instant now) {
        return view(expireTask(task, now));
    }

    public TaskView finishExecution(TaskRecord executing, StructuredIntent intent, long reserved, Instant now) {
        ExecutionResult result;
        long executionStarted = System.nanoTime();
        try {
            result = runInPool(intent, executing, now);
        } catch (Exception failure) {
            metrics.execution(elapsedMillis(executionStarted), false);
            return failExecution(executing, reserved, failure);
        }
        metrics.execution(elapsedMillis(executionStarted), true);
        long actual = costEstimator.actualCredits(intent, result.scannedRows());
        budgetService.settle(executing.caller().budgetKey(), reserved, actual, executing.taskId(), clock.instant());
        Instant finishedAt = clock.instant();
        TaskRecord next = executing.toBuilder()
                .state(TaskState.SUCCEEDED)
                .resultJson(jsonSupport.write(result.rows()))
                .redactionApplied(result.redactionApplied())
                .actualCredits(actual)
                .updatedAt(finishedAt)
                .build();
        TaskRecord finished = persist(next, executing, AuditEventType.EXECUTION_SUCCEEDED,
                AuditTrail.payload("rows", result.rows().size(), "actualCredits", actual));
        auditTrail.append(finished.taskId(), AuditEventType.BUDGET_SETTLED,
                AuditTrail.payload("actualCredits", actual), finishedAt);
        metrics.credits(actual);
        metrics.outcome("succeeded", null);
        return view(finished);
    }

    private TaskView process(TaskRecord task) {
        TaskRecord current = transition(task, TaskState.EVALUATING, builder -> builder,
                AuditEventType.INTENT_EVALUATING, AuditTrail.payload("scene", task.scene()));

        Optional<String> destructive = destructiveIntentScreen.screen(current.rawIntent());
        if (destructive.isPresent()) {
            return block(current, FailureCategory.DANGEROUS_OP_BLOCKED, destructive.get(), false);
        }

        StructuredIntent intent;
        Future<StructuredIntent> future = null;
        long parseStarted = System.nanoTime();
        try {
            TaskCommand command = new TaskCommand(current.idempotencyKey(), current.caller(), current.scene(),
                    current.rawIntent(), current.faultProfile());
            future = aiExecutor.submit(() -> intentParser.parse(command));
            intent = future.get(properties.parseTimeoutMs(), TimeUnit.MILLISECONDS);
            metrics.parse(elapsedMillis(parseStarted), true);
        } catch (TimeoutException timeout) {
            cancel(future);
            metrics.parse(elapsedMillis(parseStarted), false);
            return block(current, FailureCategory.AI_TIMEOUT_OR_MALFORMED, "AI 解析超时", true);
        } catch (ExecutionException failure) {
            metrics.parse(elapsedMillis(parseStarted), false);
            return block(current, FailureCategory.AI_TIMEOUT_OR_MALFORMED,
                    "AI 输出不可用: " + rootMessage(failure), true);
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            metrics.parse(elapsedMillis(parseStarted), false);
            return block(current, FailureCategory.AI_TIMEOUT_OR_MALFORMED, "受理线程被中断", true);
        } catch (RejectedExecutionException rejected) {
            metrics.parse(elapsedMillis(parseStarted), false);
            return block(current, FailureCategory.AI_TIMEOUT_OR_MALFORMED, "解析线程池已满", true);
        }

        String intentJson = jsonSupport.write(intent);
        current = update(current, builder -> builder.structuredIntentJson(intentJson),
                AuditEventType.INTENT_PARSED, AuditTrail.payload("intent", intentJson));

        GuardResult guard = semanticGuard.check(intent, current.caller());
        if (!guard.passed()) {
            return block(current, guard.category(), guard.detail(), true);
        }
        current = update(current, builder -> builder, AuditEventType.SEMANTIC_PASSED,
                AuditTrail.payload("target", targetOf(intent)));

        long estimatedRows = costEstimator.estimatedRows(intent);
        RiskDecision risk = riskEvaluator.evaluate(intent, estimatedRows);
        if (risk.level() == RiskLevel.BLOCK) {
            return block(current, risk.failureCategory(), risk.reason(), true);
        }
        long estimatedCredits = costEstimator.estimatedCredits(intent, estimatedRows);
        if (!budgetService.reserve(current.caller().budgetKey(), estimatedCredits)) {
            return block(current, FailureCategory.COST_LIMIT_EXCEEDED,
                    "预算不足，预估 " + estimatedCredits + " credit", true);
        }
        current = update(current,
                builder -> builder.riskLevel(risk.level()).estimatedCredits(estimatedCredits),
                AuditEventType.RISK_DECISION,
                AuditTrail.payload("risk", risk.level().name(), "reason", risk.reason(),
                        "estimatedRows", estimatedRows, "estimatedCredits", estimatedCredits));
        auditTrail.append(current.taskId(), AuditEventType.BUDGET_RESERVED,
                AuditTrail.payload("amount", estimatedCredits), clock.instant());

        if (risk.level() == RiskLevel.SUSPEND) {
            return suspend(current, clock.instant());
        }

        TaskRecord executing = transition(current, TaskState.EXECUTING, builder -> builder,
                AuditEventType.EXECUTION_STARTED, AuditTrail.payload("reservedCredits", estimatedCredits));
        return finishExecution(executing, intent, estimatedCredits, clock.instant());
    }

    private TaskView suspend(TaskRecord current, Instant now) {
        String ticketId = UUID.randomUUID().toString();
        Instant expiresAt = now.plus(properties.confirmationTtl());
        TaskRecord next = current.toBuilder()
                .state(TaskState.PENDING_CONFIRMATION)
                .confirmationTicket(ticketId)
                .updatedAt(now)
                .build();
        transactionTemplate.executeWithoutResult(status -> {
            confirmationRepository.insert(new ConfirmationTicket(ticketId, current.taskId(), TicketState.PENDING,
                    expiresAt, null, null, null, now, 0));
            if (!taskRepository.casUpdate(next, current)) {
                throw new TaskStateConflictException(current.taskId());
            }
            auditTrail.append(current.taskId(), AuditEventType.CONFIRMATION_REQUIRED,
                    AuditTrail.payload("ticket", ticketId, "expiresAt", expiresAt.toString(),
                            "risk", current.riskLevel() == null ? null : current.riskLevel().name()), now);
        });
        metrics.outcome("suspended", null);
        return view(task(current.taskId()));
    }

    private TaskView block(TaskRecord current, FailureCategory category, String detail, boolean chargeParseCost) {
        Instant now = clock.instant();
        long charged = 0;
        if (chargeParseCost && budgetService.charge(current.caller().budgetKey(),
                costEstimator.parseCost(), current.taskId(), now)) {
            charged = costEstimator.parseCost();
        }
        if (!current.state().canTransitionTo(TaskState.BLOCKED)) {
            throw new TaskStateConflictException(current.taskId());
        }
        long actualCredits = charged;
        TaskRecord next = current.toBuilder()
                .state(TaskState.BLOCKED)
                .failure(category, detail)
                .actualCredits(actualCredits)
                .updatedAt(now)
                .build();
        transactionTemplate.executeWithoutResult(status -> {
            if (!taskRepository.casUpdate(next, current)) {
                throw new TaskStateConflictException(current.taskId());
            }
            if (actualCredits > 0) {
                auditTrail.append(current.taskId(), AuditEventType.SEMANTIC_BLOCKED,
                        AuditTrail.payload("category", category == null ? null : category.name()), now);
                auditTrail.append(current.taskId(), AuditEventType.BUDGET_CHARGED,
                        AuditTrail.payload("amount", actualCredits), now);
            }
            auditTrail.append(current.taskId(), AuditEventType.TASK_BLOCKED,
                    AuditTrail.payload("category", category == null ? null : category.name(),
                            "detail", detail, "actualCredits", actualCredits), now);
        });
        metrics.outcome("blocked", category == null ? null : category.name());
        return view(task(current.taskId()));
    }

    private TaskView failExecution(TaskRecord executing, long reserved, Exception failure) {
        long actual = costEstimator.parseCost();
        budgetService.settle(executing.caller().budgetKey(), reserved, actual, executing.taskId(), clock.instant());
        Instant now = clock.instant();
        TaskRecord next = executing.toBuilder()
                .state(TaskState.FAILED)
                .failureDetail("执行失败: " + rootMessage(failure))
                .actualCredits(actual)
                .updatedAt(now)
                .build();
        TaskRecord finished = persist(next, executing, AuditEventType.EXECUTION_FAILED,
                AuditTrail.payload("error", rootMessage(failure), "actualCredits", actual));
        auditTrail.append(finished.taskId(), AuditEventType.BUDGET_SETTLED,
                AuditTrail.payload("actualCredits", actual), now);
        metrics.outcome("failed", null);
        return view(finished);
    }

    private TaskRecord expireTask(TaskRecord task, Instant now) {
        transactionTemplate.executeWithoutResult(status -> {
            TaskRecord current = taskRepository.findById(task.taskId())
                    .orElseThrow(() -> new ResourceNotFoundException("任务不存在: " + task.taskId()));
            if (current.state() != TaskState.PENDING_CONFIRMATION) {
                return;
            }
            budgetService.refund(current.caller().budgetKey(), current.estimatedCredits(), current.taskId(), now);
            TaskRecord next = current.toBuilder().state(TaskState.EXPIRED).actualCredits(0).updatedAt(now).build();
            if (!taskRepository.casUpdate(next, current)) {
                throw new TaskStateConflictException(current.taskId());
            }
            auditTrail.append(current.taskId(), AuditEventType.CONFIRMATION_EXPIRED,
                    AuditTrail.payload("ticket", current.confirmationTicket()), now);
            auditTrail.append(current.taskId(), AuditEventType.BUDGET_REFUNDED,
                    AuditTrail.payload("amount", current.estimatedCredits()), now);
            auditTrail.append(current.taskId(), AuditEventType.TASK_EXPIRED, Map.of(), now);
        });
        TaskRecord expired = taskRepository.findById(task.taskId()).orElseThrow();
        if (task.state() == TaskState.PENDING_CONFIRMATION && expired.state() == TaskState.EXPIRED) {
            metrics.outcome("expired", null);
        }
        return expired;
    }

    private ExecutionResult runInPool(StructuredIntent intent, TaskRecord task, Instant now) {
        Future<ExecutionResult> future = queryExecutor.submit(() -> {
            if (intent instanceof QueryIntent query) {
                return executor.executeQuery(query, task.caller());
            }
            if (intent instanceof ActionIntent action) {
                return executor.executeAction(action, task.caller(), task.taskId(), now);
            }
            throw new IllegalStateException("未知意图类型");
        });
        try {
            return future.get(properties.queryTimeoutSeconds() + 2L, TimeUnit.SECONDS);
        } catch (TimeoutException timeout) {
            future.cancel(true);
            throw new ExecutionTimeoutException("受控执行超时");
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new ExecutionTimeoutException("受控执行被中断");
        } catch (ExecutionException failure) {
            throw new IllegalStateException("受控执行失败: " + rootMessage(failure), failure);
        }
    }

    private TaskRecord transition(TaskRecord current, TaskState nextState,
                                  UnaryOperator<TaskRecord.Builder> mutation,
                                  AuditEventType event, Map<String, Object> payload) {
        if (!current.state().canTransitionTo(nextState)) {
            throw new TaskStateConflictException(current.taskId());
        }
        TaskRecord.Builder builder = current.toBuilder().state(nextState).updatedAt(clock.instant());
        TaskRecord next = mutation.apply(builder).build();
        return persist(next, current, event, payload);
    }

    private TaskRecord update(TaskRecord current, UnaryOperator<TaskRecord.Builder> mutation,
                              AuditEventType event, Map<String, Object> payload) {
        TaskRecord.Builder builder = current.toBuilder().updatedAt(clock.instant());
        TaskRecord next = mutation.apply(builder).build();
        return persist(next, current, event, payload);
    }

    private TaskRecord persist(TaskRecord next, TaskRecord expected, AuditEventType event,
                               Map<String, Object> payload) {
        transactionTemplate.executeWithoutResult(status -> {
            if (!taskRepository.casUpdate(next, expected)) {
                throw new TaskStateConflictException(next.taskId());
            }
            auditTrail.append(next.taskId(), event, payload, next.updatedAt());
        });
        return taskRepository.findById(next.taskId())
                .orElseThrow(() -> new IllegalStateException("任务在更新后消失: " + next.taskId()));
    }

    private void cancel(Future<?> future) {
        if (future != null) {
            future.cancel(true);
        }
    }

    private long elapsedMillis(long startedNanos) {
        return (System.nanoTime() - startedNanos) / 1_000_000;
    }

    private String targetOf(StructuredIntent intent) {
        if (intent instanceof QueryIntent query) {
            return query.metricCode();
        }
        if (intent instanceof ActionIntent action) {
            return action.templateCode();
        }
        return "unknown";
    }

    private void ensureSameRequest(TaskRecord existing, String fingerprint) {
        if (existing.requestFingerprint() != null && !existing.requestFingerprint().equals(fingerprint)) {
            throw new ConflictException("幂等键已用于不同请求，已有任务: " + existing.taskId());
        }
    }

    private String fingerprint(TaskCommand command) {
        String raw = command.caller().userId() + "|" + command.caller().role() + "|"
                + command.caller().deptId() + "|" + command.scene() + "|"
                + command.intentText() + "|" + command.faultProfile();
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256")
                    .digest(raw.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("运行环境缺少 SHA-256", exception);
        }
    }

    private String rootMessage(Throwable throwable) {
        Throwable current = throwable;
        while (current.getCause() != null) {
            current = current.getCause();
        }
        String message = current.getMessage();
        if (message != null && !message.isBlank()) {
            return message;
        }
        return current.getClass().getSimpleName();
    }
}
