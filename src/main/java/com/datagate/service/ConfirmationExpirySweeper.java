package com.datagate.service;

import com.datagate.domain.ConfirmationTicket;
import com.datagate.store.ConfirmationRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Instant;
import java.util.List;

@Component
public class ConfirmationExpirySweeper {

    private static final Logger log = LoggerFactory.getLogger(ConfirmationExpirySweeper.class);

    private final ConfirmationRepository confirmationRepository;
    private final TaskOrchestrator orchestrator;
    private final Clock clock;

    public ConfirmationExpirySweeper(ConfirmationRepository confirmationRepository,
                                     TaskOrchestrator orchestrator, Clock clock) {
        this.confirmationRepository = confirmationRepository;
        this.orchestrator = orchestrator;
        this.clock = clock;
    }

    @Scheduled(fixedDelayString = "${datagate.confirmation-sweep-delay-ms:30000}")
    public void sweep() {
        Instant now = clock.instant();
        List<ConfirmationTicket> expired = confirmationRepository.findExpiredPending(now, 100);
        for (ConfirmationTicket ticket : expired) {
            try {
                orchestrator.expireIfNeeded(orchestrator.task(ticket.taskId()));
            } catch (RuntimeException exception) {
                log.warn("清理过期确认单失败 ticket={} task={}", ticket.ticket(), ticket.taskId(), exception);
            }
        }
    }
}
