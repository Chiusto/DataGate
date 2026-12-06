package com.datagate;

import com.datagate.domain.CallerContext;
import com.datagate.domain.FaultProfile;
import com.datagate.domain.Role;
import com.datagate.domain.TaskCommand;
import com.datagate.domain.TaskState;
import com.datagate.service.ConfirmationService;
import com.datagate.service.Decision;
import com.datagate.service.TaskOrchestrator;
import com.datagate.service.TaskView;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.context.ConfigurableApplicationContext;

import java.nio.file.Path;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;

class RestartRecoveryTest {

    @TempDir
    Path dataDir;

    @Test
    void pendingConfirmationSurvivesRestart() {
        String url = "jdbc:h2:file:" + dataDir.resolve("datagate").toAbsolutePath().toString().replace('\\', '/')
                + ";MODE=MySQL;DATABASE_TO_LOWER=TRUE";
        String taskId;
        String ticket;

        try (ConfigurableApplicationContext context = start(url)) {
            TaskView suspended = context.getBean(TaskOrchestrator.class).submit(new TaskCommand(
                    UUID.randomUUID().toString(), new CallerContext("restart-user", Role.OPS, "EAST"),
                    "OPS_ACTION", "把订单 O1001 标记为已发货", FaultProfile.HIGH_RISK_ACTION));
            assertEquals(TaskState.PENDING_CONFIRMATION, suspended.state());
            taskId = suspended.taskId();
            ticket = suspended.confirmationTicket();
        }

        try (ConfigurableApplicationContext context = start(url)) {
            TaskView approved = context.getBean(ConfirmationService.class)
                    .confirm(ticket, Decision.APPROVE, "restart-approver", UUID.randomUUID().toString());
            assertEquals(taskId, approved.taskId());
            assertEquals(TaskState.SUCCEEDED, approved.state());
        }
    }

    private ConfigurableApplicationContext start(String url) {
        return new SpringApplicationBuilder(DataGateApplication.class)
                .web(WebApplicationType.NONE)
                .run("--spring.datasource.url=" + url,
                        "--spring.sql.init.mode=always",
                        "--datagate.ai.provider=mock",
                        "--datagate.confirmation-sweep-delay-ms=600000");
    }
}
