package com.datagate.domain;

import java.util.Set;

public record MetricDefinition(
        String metricCode,
        String displayName,
        String domain,
        String defaultPeriod,
        Set<String> allowedPeriods,
        Set<String> allowedDimensions,
        java.util.Map<String, String> dimensionColumns,
        String unit,
        String currency,
        Set<Role> allowedRoles,
        String sqlTemplate,
        int maxRows,
        boolean sensitive
) {
}
