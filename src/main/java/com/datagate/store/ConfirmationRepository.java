package com.datagate.store;

import com.datagate.domain.ConfirmationTicket;
import com.datagate.domain.TicketState;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.util.List;
import java.util.Optional;

@Repository
public class ConfirmationRepository {

    private final JdbcTemplate jdbc;

    public ConfirmationRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public void insert(ConfirmationTicket ticket) {
        jdbc.update("""
                        INSERT INTO confirmation_ticket (ticket, task_id, ticket_state, expires_at,
                            approver_id, decision_at, callback_key, created_at, version)
                        VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)
                        """,
                ticket.ticket(), ticket.taskId(), ticket.state().name(),
                java.sql.Timestamp.from(ticket.expiresAt()), ticket.approverId(),
                ticket.decisionAt() == null ? null : java.sql.Timestamp.from(ticket.decisionAt()),
                ticket.callbackKey(), java.sql.Timestamp.from(ticket.createdAt()), ticket.version());
    }

    public Optional<ConfirmationTicket> find(String ticket) {
        List<ConfirmationTicket> rows = jdbc.query(
                "SELECT * FROM confirmation_ticket WHERE ticket = ?",
                (rs, rowNum) -> map(rs), ticket);
        return rows.stream().findFirst();
    }

    public boolean markPendingAs(String ticket, TicketState target, String approverId,
                                 String callbackKey, Instant now) {
        int updated = jdbc.update("""
                        UPDATE confirmation_ticket SET ticket_state = ?, approver_id = ?, decision_at = ?,
                            callback_key = ?, version = version + 1
                        WHERE ticket = ? AND ticket_state = 'PENDING'
                        """,
                target.name(), approverId, java.sql.Timestamp.from(now), callbackKey, ticket);
        return updated == 1;
    }

    public boolean markExpired(String ticket, Instant now) {
        int updated = jdbc.update("""
                        UPDATE confirmation_ticket SET ticket_state = 'EXPIRED', decision_at = ?,
                            version = version + 1
                        WHERE ticket = ? AND ticket_state = 'PENDING'
                        """,
                java.sql.Timestamp.from(now), ticket);
        return updated == 1;
    }

    public List<ConfirmationTicket> findExpiredPending(Instant now, int limit) {
        return jdbc.query("""
                        SELECT * FROM confirmation_ticket
                        WHERE ticket_state = 'PENDING' AND expires_at < ?
                        ORDER BY expires_at
                        LIMIT ?
                        """,
                (rs, rowNum) -> map(rs), java.sql.Timestamp.from(now), limit);
    }

    private ConfirmationTicket map(ResultSet rs) throws SQLException {
        String approver = rs.getString("approver_id");
        java.sql.Timestamp decision = rs.getTimestamp("decision_at");
        String callback = rs.getString("callback_key");
        return new ConfirmationTicket(
                rs.getString("ticket"),
                rs.getString("task_id"),
                TicketState.valueOf(rs.getString("ticket_state")),
                rs.getTimestamp("expires_at").toInstant(),
                approver,
                decision == null ? null : decision.toInstant(),
                callback,
                rs.getTimestamp("created_at").toInstant(),
                rs.getInt("version"));
    }
}
