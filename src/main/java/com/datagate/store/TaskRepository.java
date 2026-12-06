package com.datagate.store;

import com.datagate.domain.FailureCategory;
import com.datagate.domain.FaultProfile;
import com.datagate.domain.RiskLevel;
import com.datagate.domain.Role;
import com.datagate.domain.TaskRecord;
import com.datagate.domain.TaskState;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.util.List;
import java.util.Optional;

@Repository
public class TaskRepository {

    private static final String COLUMNS = """
            task_id, idempotency_key, request_fingerprint, user_id, caller_role, dept_id, scene, raw_intent, fault_profile,
            structured_intent, task_state, failure_category, failure_detail, risk_level, result_json,
            redaction_applied, estimated_credits, actual_credits, confirmation_ticket, created_at, updated_at, version
            """;

    private final JdbcTemplate jdbc;

    public TaskRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public void insert(TaskRecord task) throws DuplicateKeyException {
        jdbc.update("""
                        INSERT INTO task (task_id, idempotency_key, request_fingerprint, user_id, caller_role,
                            dept_id, scene, raw_intent, fault_profile, structured_intent, task_state, failure_category,
                            failure_detail, risk_level, result_json, redaction_applied, estimated_credits,
                            actual_credits, confirmation_ticket, created_at, updated_at, version)
                        VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                        """,
                task.taskId(), task.idempotencyKey(), task.requestFingerprint(), task.userId(),
                task.role().name(), task.deptId(),
                task.scene(), task.rawIntent(), task.faultProfile().name(), task.structuredIntentJson(),
                task.state().name(), name(task.failureCategory()), task.failureDetail(), name(task.riskLevel()),
                task.resultJson(), task.redactionApplied(), task.estimatedCredits(), task.actualCredits(),
                task.confirmationTicket(), java.sql.Timestamp.from(task.createdAt()),
                java.sql.Timestamp.from(task.updatedAt()), task.version());
    }

    public Optional<TaskRecord> findById(String taskId) {
        return find("SELECT " + COLUMNS + " FROM task WHERE task_id = ?", taskId);
    }

    public Optional<TaskRecord> findByIdempotencyKey(String idempotencyKey) {
        return find("SELECT " + COLUMNS + " FROM task WHERE idempotency_key = ?", idempotencyKey);
    }

    public boolean casUpdate(TaskRecord next, TaskRecord expected) {
        int updated = jdbc.update("""
                        UPDATE task SET structured_intent = ?, task_state = ?, failure_category = ?,
                            failure_detail = ?, risk_level = ?, result_json = ?, redaction_applied = ?,
                            estimated_credits = ?, actual_credits = ?, confirmation_ticket = ?,
                            updated_at = ?, version = ?
                        WHERE task_id = ? AND task_state = ? AND version = ?
                        """,
                next.structuredIntentJson(), next.state().name(), name(next.failureCategory()),
                next.failureDetail(), name(next.riskLevel()), next.resultJson(), next.redactionApplied(),
                next.estimatedCredits(), next.actualCredits(), next.confirmationTicket(),
                java.sql.Timestamp.from(next.updatedAt()), next.version(),
                next.taskId(), expected.state().name(), expected.version());
        return updated == 1;
    }

    public long countByState(TaskState state) {
        Long value = jdbc.queryForObject("SELECT COUNT(*) FROM task WHERE task_state = ?", Long.class, state.name());
        return value == null ? 0 : value;
    }

    private Optional<TaskRecord> find(String sql, String value) {
        List<TaskRecord> rows = jdbc.query(sql, (rs, rowNum) -> map(rs), value);
        return rows.stream().findFirst();
    }

    private TaskRecord map(ResultSet rs) throws SQLException {
        String category = rs.getString("failure_category");
        String risk = rs.getString("risk_level");
        return new TaskRecord(
                rs.getString("task_id"),
                rs.getString("idempotency_key"),
                rs.getString("request_fingerprint"),
                rs.getString("user_id"),
                Role.valueOf(rs.getString("caller_role")),
                rs.getString("dept_id"),
                rs.getString("scene"),
                rs.getString("raw_intent"),
                FaultProfile.valueOf(rs.getString("fault_profile")),
                rs.getString("structured_intent"),
                TaskState.valueOf(rs.getString("task_state")),
                category == null ? null : FailureCategory.valueOf(category),
                rs.getString("failure_detail"),
                risk == null ? null : RiskLevel.valueOf(risk),
                rs.getString("result_json"),
                rs.getBoolean("redaction_applied"),
                rs.getLong("estimated_credits"),
                rs.getLong("actual_credits"),
                rs.getString("confirmation_ticket"),
                timestamp(rs, "created_at"),
                timestamp(rs, "updated_at"),
                rs.getInt("version"));
    }

    private Instant timestamp(ResultSet rs, String column) throws SQLException {
        return rs.getTimestamp(column).toInstant();
    }

    private String name(Enum<?> value) {
        return value == null ? null : value.name();
    }
}
