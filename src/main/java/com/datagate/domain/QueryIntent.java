package com.datagate.domain;

import java.util.List;
import java.util.Map;

public record QueryIntent(
        String metricCode,
        List<String> dimensions,
        Map<String, String> filters,
        String period,
        String currency,
        String derivedExpression,
        List<String> selectFields
) implements StructuredIntent {

    public QueryIntent {
        dimensions = dimensions == null ? List.of() : List.copyOf(dimensions);
        filters = filters == null ? Map.of() : Map.copyOf(filters);
        selectFields = selectFields == null ? List.of() : List.copyOf(selectFields);
    }

    public String filter(String key) {
        return filters.get(key);
    }
}
