package com.datagate.domain;

import java.time.Instant;

public record ConfirmationTicket(
        String ticket,
        String taskId,
        TicketState state,
        Instant expiresAt,
        String approverId,
        Instant decisionAt,
        String callbackKey,
        Instant createdAt,
        int version
) {
}
