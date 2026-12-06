package com.datagate.store;

import com.datagate.domain.MetricDefinition;
import com.datagate.domain.Role;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

@Repository
public class MetricRepository {

    private final JdbcTemplate jdbc;

    public MetricRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public Optional<MetricDefinition> findByCode(String metricCode) {
        List<MetricDefinition> rows = jdbc.query(
                "SELECT * FROM metric_definition WHERE metric_code = ?",
                (rs, rowNum) -> map(rs.getNString("metric_code"), rs.getNString("display_name"),
                        rs.getNString("domain_name"), rs.getNString("default_period"),
                        rs.getNString("allowed_periods"), rs.getNString("allowed_dimensions"),
                        rs.getNString("dimension_columns"), rs.getNString("unit_name"),
                        rs.getNString("currency"), rs.getNString("allowed_roles"),
                        rs.getNString("sql_template"), rs.getInt("max_rows"), rs.getBoolean("sensitive")),
                metricCode);
        return rows.stream().findFirst();
    }

    public List<MetricDefinition> findAll() {
        return jdbc.query("SELECT * FROM metric_definition ORDER BY metric_code",
                (rs, rowNum) -> map(rs.getNString("metric_code"), rs.getNString("display_name"),
                        rs.getNString("domain_name"), rs.getNString("default_period"),
                        rs.getNString("allowed_periods"), rs.getNString("allowed_dimensions"),
                        rs.getNString("dimension_columns"), rs.getNString("unit_name"),
                        rs.getNString("currency"), rs.getNString("allowed_roles"),
                        rs.getNString("sql_template"), rs.getInt("max_rows"), rs.getBoolean("sensitive")));
    }

    private MetricDefinition map(String code, String displayName, String domain, String defaultPeriod,
                                 String allowedPeriods, String allowedDimensions, String dimensionColumns,
                                 String unit, String currency, String allowedRoles, String sqlTemplate,
                                 int maxRows, boolean sensitive) {
        Set<String> periods = csv(allowedPeriods);
        Set<String> dimensions = csv(allowedDimensions);
        Set<Role> roles = csv(allowedRoles).stream().map(Role::valueOf).collect(Collectors.toCollection(LinkedHashSet::new));
        return new MetricDefinition(code, displayName, domain, defaultPeriod, periods, dimensions,
                dimensionColumns(dimensionColumns), unit, currency, roles, sqlTemplate, maxRows, sensitive);
    }

    private Set<String> csv(String value) {
        if (value == null || value.isBlank()) {
            return Set.of();
        }
        return Arrays.stream(value.split(","))
                .map(String::trim)
                .filter(part -> !part.isEmpty())
                .collect(Collectors.toCollection(LinkedHashSet::new));
    }

    private Map<String, String> dimensionColumns(String value) {
        Map<String, String> columns = new LinkedHashMap<>();
        if (value == null || value.isBlank()) {
            return columns;
        }
        for (String entry : value.split(",")) {
            String[] pair = entry.split("=", 2);
            if (pair.length == 2 && !pair[0].isBlank()) {
                columns.put(pair[0].trim(), pair[1].trim());
            }
        }
        return columns;
    }
}
