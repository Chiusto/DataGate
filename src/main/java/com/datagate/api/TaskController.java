package com.datagate.api;

import com.datagate.auth.ApiKeyAuthenticator;
import com.datagate.domain.AuditEvent;
import com.datagate.domain.CallerContext;
import com.datagate.domain.FaultProfile;
import com.datagate.domain.TaskCommand;
import com.datagate.service.AuditQueryService;
import com.datagate.service.BadRequestException;
import com.datagate.service.TaskOrchestrator;
import com.datagate.service.TaskView;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Locale;

@RestController
@RequestMapping("/api/v1")
public class TaskController {

    private final TaskOrchestrator orchestrator;
    private final AuditQueryService auditQueryService;
    private final ApiKeyAuthenticator authenticator;

    public TaskController(TaskOrchestrator orchestrator, AuditQueryService auditQueryService,
                          ApiKeyAuthenticator authenticator) {
        this.orchestrator = orchestrator;
        this.auditQueryService = auditQueryService;
        this.authenticator = authenticator;
    }

    @PostMapping("/tasks")
    public TaskView submit(@RequestHeader(value = "X-API-Key", required = false) String apiKey,
                           @Valid @RequestBody SubmitTaskRequest request) {
        CallerContext caller = authenticator.authenticate(apiKey);
        TaskCommand command = new TaskCommand(request.idempotencyKey(), caller, request.scene(),
                request.intent(), profile(request.faultProfile()));
        return orchestrator.submit(command);
    }

    @GetMapping("/tasks/{taskId}")
    public TaskView get(@PathVariable String taskId) {
        return orchestrator.get(taskId);
    }

    @GetMapping("/tasks/{taskId}/audit")
    public List<AuditEventView> audit(@PathVariable String taskId) {
        return auditQueryService.events(taskId).stream()
                .map(this::view)
                .toList();
    }

    private AuditEventView view(AuditEvent event) {
        return new AuditEventView(event.seq(), event.type(), event.payload(), event.createdAt());
    }

    private FaultProfile profile(String value) {
        if (value == null || value.isBlank()) {
            return FaultProfile.NORMAL;
        }
        try {
            return FaultProfile.valueOf(value.trim().toUpperCase(Locale.ROOT));
        } catch (RuntimeException exception) {
            throw new BadRequestException("非法故障画像: " + value);
        }
    }
}
