package com.datagate.api;

import com.datagate.domain.AuditEventType;

import java.time.Instant;

public record AuditEventView(int seq, AuditEventType type, String payload, Instant createdAt) {
}
