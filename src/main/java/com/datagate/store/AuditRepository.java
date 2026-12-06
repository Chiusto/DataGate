package com.datagate.store;

import com.datagate.domain.AuditEvent;
import com.datagate.domain.AuditEventType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.time.Instant;
import java.util.List;

@Repository
public class AuditRepository {

    private final JdbcTemplate jdbc;

    public AuditRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public void append(String taskId, AuditEventType type, String payload, Instant now) {
        Integer next = jdbc.queryForObject(
                "SELECT COALESCE(MAX(seq), 0) + 1 FROM audit_event WHERE task_id = ?",
                Integer.class, taskId);
        int seq = next == null ? 1 : next;
        jdbc.update("""
                        INSERT INTO audit_event (task_id, seq, event_type, payload, created_at)
                        VALUES (?, ?, ?, ?, ?)
                        """,
                taskId, seq, type.name(), payload, java.sql.Timestamp.from(now));
    }

    public List<AuditEvent> findByTaskId(String taskId) {
        return jdbc.query("""
                        SELECT seq, event_type, payload, created_at
                        FROM audit_event WHERE task_id = ? ORDER BY seq
                        """,
                (rs, rowNum) -> new AuditEvent(rs.getInt("seq"),
                        AuditEventType.valueOf(rs.getString("event_type")),
                        rs.getString("payload"),
                        rs.getTimestamp("created_at").toInstant()),
                taskId);
    }
}
