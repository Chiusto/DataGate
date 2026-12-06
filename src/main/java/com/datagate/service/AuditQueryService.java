package com.datagate.service;

import com.datagate.audit.AuditTrail;
import com.datagate.domain.AuditEvent;
import org.springframework.stereotype.Service;

import java.util.List;

@Service
public class AuditQueryService {

    private final AuditTrail auditTrail;
    private final TaskOrchestrator orchestrator;

    public AuditQueryService(AuditTrail auditTrail, TaskOrchestrator orchestrator) {
        this.auditTrail = auditTrail;
        this.orchestrator = orchestrator;
    }

    public List<AuditEvent> events(String taskId) {
        orchestrator.task(taskId);
        return auditTrail.findByTaskId(taskId);
    }
}
