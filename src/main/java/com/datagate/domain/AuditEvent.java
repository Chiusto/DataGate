package com.datagate.domain;

import java.time.Instant;

public record AuditEvent(int seq, AuditEventType type, String payload, Instant createdAt) {
}
