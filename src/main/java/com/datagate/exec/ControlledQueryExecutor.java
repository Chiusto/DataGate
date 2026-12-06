package com.datagate.exec;

import com.datagate.config.DataGateProperties;
import com.datagate.domain.ActionIntent;
import com.datagate.domain.CallerContext;
import com.datagate.domain.MetricDefinition;
import com.datagate.domain.QueryIntent;
import com.datagate.guard.RedactionResult;
import com.datagate.guard.Redactor;
import com.datagate.store.MetricRepository;
import org.springframework.jdbc.core.ConnectionCallback;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.ResultSetMetaData;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

@Component
public class ControlledQueryExecutor {

    private final JdbcTemplate jdbc;
    private final DataGateProperties properties;
    private final MetricRepository metricRepository;
    private final Redactor redactor;

    public ControlledQueryExecutor(JdbcTemplate jdbc, DataGateProperties properties,
                                   MetricRepository metricRepository, Redactor redactor) {
        this.jdbc = jdbc;
        this.properties = properties;
        this.metricRepository = metricRepository;
        this.redactor = redactor;
    }

    public ExecutionResult executeQuery(QueryIntent intent, CallerContext caller) {
        MetricDefinition metric = metricRepository.findByCode(intent.metricCode())
                .orElseThrow(() -> new IllegalStateException("指标未通过校验却被执行: " + intent.metricCode()));
        String sql = metric.sqlTemplate()
                .replace("{{select}}", selectList(intent.dimensions(), metric))
                .replace("{{groupBy}}", groupBy(intent.dimensions(), metric));
        LocalDate end = properties.businessDate();
        LocalDate start = end.minusDays(days(intent.period()));

        return jdbc.execute((ConnectionCallback<ExecutionResult>) connection -> {
            boolean previousReadOnly = connection.isReadOnly();
            connection.setReadOnly(true);
            try (PreparedStatement statement = connection.prepareStatement(sql)) {
                statement.setQueryTimeout(properties.queryTimeoutSeconds());
                statement.setMaxRows(metric.maxRows());
                statement.setObject(1, start);
                statement.setObject(2, end);
                statement.setString(3, caller.deptId());
                try (ResultSet resultSet = statement.executeQuery()) {
                    List<Map<String, Object>> rows = readRows(resultSet);
                    RedactionResult redacted = redactor.redact(rows, caller);
                    return new ExecutionResult(redacted.rows(), rows.size(), 0, redacted.applied());
                }
            } finally {
                connection.setReadOnly(previousReadOnly);
            }
        });
    }

    public ExecutionResult executeAction(ActionIntent intent, CallerContext caller, String taskId, Instant now) {
        ActionTemplate template = ActionTemplate.byCode(intent.templateCode())
                .orElseThrow(() -> new IllegalStateException("动作模板未通过校验却被执行: " + intent.templateCode()));
        return jdbc.execute((ConnectionCallback<ExecutionResult>) connection -> {
            boolean previousReadOnly = connection.isReadOnly();
            connection.setReadOnly(false);
            try {
                long affected = switch (template) {
                    case WRITE_OPS_LOG -> writeOpsLog(connection, intent, taskId, now);
                    case UPDATE_ORDER_STATUS -> updateOrderStatus(connection, intent, caller);
                    case DROP_ORDER_TABLE -> throw new IllegalStateException("破坏性动作不得执行");
                };
                Map<String, Object> row = new LinkedHashMap<>();
                row.put("action", template.code());
                row.put("affected_rows", affected);
                return new ExecutionResult(List.of(row), 1, affected, false);
            } finally {
                connection.setReadOnly(previousReadOnly);
            }
        });
    }

    private long writeOpsLog(java.sql.Connection connection, ActionIntent intent, String taskId, Instant now)
            throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(
                "INSERT INTO ops_action_log (task_id, action_code, target_id, note, created_at) VALUES (?, ?, ?, ?, ?)")) {
            statement.setQueryTimeout(properties.queryTimeoutSeconds());
            statement.setString(1, taskId);
            statement.setString(2, intent.templateCode());
            statement.setString(3, intent.param("targetId"));
            statement.setString(4, intent.param("note"));
            statement.setTimestamp(5, Timestamp.from(now));
            return statement.executeUpdate();
        }
    }

    private long updateOrderStatus(java.sql.Connection connection, ActionIntent intent, CallerContext caller)
            throws SQLException {
        String orderId = intent.param("orderId");
        String status = intent.param("status");
        if (orderId == null || status == null) {
            throw new SQLException("动作参数缺失");
        }
        try (PreparedStatement statement = connection.prepareStatement(
                "UPDATE fact_order SET order_status = ? WHERE order_id = ? AND dept_id = ?")) {
            statement.setQueryTimeout(properties.queryTimeoutSeconds());
            statement.setString(1, status);
            statement.setString(2, orderId);
            statement.setString(3, caller.deptId());
            return statement.executeUpdate();
        }
    }

    private String selectList(List<String> dimensions, MetricDefinition metric) {
        if (dimensions.isEmpty()) {
            return "'ALL' AS dim_all, ";
        }
        StringBuilder builder = new StringBuilder();
        for (String dimension : dimensions) {
            String column = metric.dimensionColumns().get(dimension.toLowerCase(Locale.ROOT));
            if (column == null) {
                throw new IllegalStateException("维度未通过校验却被执行: " + dimension);
            }
            builder.append(column).append(" AS dim_").append(dimension.toLowerCase(Locale.ROOT)).append(", ");
        }
        return builder.toString();
    }

    private String groupBy(List<String> dimensions, MetricDefinition metric) {
        if (dimensions.isEmpty()) {
            return "";
        }
        StringBuilder builder = new StringBuilder("GROUP BY ");
        for (int i = 0; i < dimensions.size(); i++) {
            if (i > 0) {
                builder.append(", ");
            }
            String column = metric.dimensionColumns().get(dimensions.get(i).toLowerCase(Locale.ROOT));
            builder.append(column);
        }
        return builder.toString();
    }

    private long days(String period) {
        return switch (period == null ? "" : period.toUpperCase(Locale.ROOT)) {
            case "DAY" -> 1;
            case "WEEK" -> 7;
            case "MONTH" -> 30;
            case "YEAR" -> 365;
            default -> 30;
        };
    }

    private List<Map<String, Object>> readRows(ResultSet resultSet) throws SQLException {
        ResultSetMetaData meta = resultSet.getMetaData();
        int columns = meta.getColumnCount();
        List<Map<String, Object>> rows = new ArrayList<>();
        while (resultSet.next()) {
            Map<String, Object> row = new LinkedHashMap<>();
            for (int index = 1; index <= columns; index++) {
                String label = meta.getColumnLabel(index);
                row.put(label, normalize(resultSet.getObject(index)));
            }
            rows.add(row);
        }
        return rows;
    }

    private Object normalize(Object value) {
        if (value instanceof java.sql.Date date) {
            return date.toLocalDate().toString();
        }
        if (value instanceof java.sql.Timestamp timestamp) {
            return timestamp.toInstant().toString();
        }
        return value;
    }
}
