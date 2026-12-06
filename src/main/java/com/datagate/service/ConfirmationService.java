package com.datagate.service;

import com.datagate.domain.ConfirmationTicket;
import com.datagate.domain.TaskRecord;
import com.datagate.domain.TaskState;
import com.datagate.domain.TicketState;
import com.datagate.store.ConfirmationRepository;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.Instant;

@Service
public class ConfirmationService {

    private final ConfirmationRepository confirmationRepository;
    private final TaskOrchestrator orchestrator;
    private final Clock clock;

    public ConfirmationService(ConfirmationRepository confirmationRepository,
                               TaskOrchestrator orchestrator, Clock clock) {
        this.confirmationRepository = confirmationRepository;
        this.orchestrator = orchestrator;
        this.clock = clock;
    }

    public TaskView confirm(String ticketId, Decision decision, String approverId, String callbackKey) {
        Instant now = clock.instant();
        ConfirmationTicket ticket = confirmationRepository.find(ticketId)
                .orElseThrow(() -> new ResourceNotFoundException("确认单不存在: " + ticketId));

        if (ticket.callbackKey() != null) {
            if (ticket.callbackKey().equals(callbackKey)) {
                return orchestrator.get(ticket.taskId());
            }
            throw new ConflictException("确认单已被其他回调处理");
        }

        TaskRecord task = orchestrator.task(ticket.taskId());
        if (ticket.state() == TicketState.PENDING && now.isAfter(ticket.expiresAt())) {
            orchestrator.expireIfNeeded(task);
            TaskRecord latest = orchestrator.task(ticket.taskId());
            if (latest.state() == TaskState.EXPIRED) {
                return orchestrator.view(latest);
            }
            ticket = confirmationRepository.find(ticketId)
                    .orElseThrow(() -> new ResourceNotFoundException("确认单不存在: " + ticketId));
            if (ticket.callbackKey() != null && ticket.callbackKey().equals(callbackKey)) {
                return orchestrator.get(ticket.taskId());
            }
            throw new ConflictException("确认单已失效");
        }
        if (ticket.state() != TicketState.PENDING) {
            throw new ConflictException("确认单已处理");
        }

        TicketState target = decision == Decision.APPROVE ? TicketState.APPROVED : TicketState.REJECTED;
        boolean marked = confirmationRepository.markPendingAs(ticketId, target, approverId, callbackKey, now);
        if (!marked) {
            ConfirmationTicket latest = confirmationRepository.find(ticketId)
                    .orElseThrow(() -> new ResourceNotFoundException("确认单不存在: " + ticketId));
            if (callbackKey.equals(latest.callbackKey())) {
                return orchestrator.get(latest.taskId());
            }
            throw new ConflictException("确认单状态已变化");
        }

        if (decision == Decision.APPROVE) {
            return orchestrator.approve(ticket.taskId(), approverId, now);
        }
        return orchestrator.reject(orchestrator.task(ticket.taskId()), now);
    }
}
