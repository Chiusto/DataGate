package com.datagate.guard;

import com.datagate.config.DataGateProperties;
import com.datagate.domain.ActionIntent;
import com.datagate.domain.QueryIntent;
import com.datagate.domain.StructuredIntent;
import org.springframework.stereotype.Component;

import java.util.Locale;

@Component
public class CostEstimator {

    private final DataGateProperties properties;

    public CostEstimator(DataGateProperties properties) {
        this.properties = properties;
    }

    public long estimatedRows(StructuredIntent intent) {
        if (intent instanceof QueryIntent query) {
            long days = switch (query.period() == null ? "" : query.period().toUpperCase(Locale.ROOT)) {
                case "DAY" -> 1;
                case "WEEK" -> 7;
                case "MONTH" -> 30;
                case "YEAR" -> 365;
                default -> 30;
            };
            return days * properties.rowsPerDayPerDept();
        }
        return 0;
    }

    public long estimatedCredits(StructuredIntent intent, long estimatedRows) {
        long scan = (estimatedRows + 999) / 1000;
        long action = intent instanceof ActionIntent ? 5 : 0;
        return properties.creditsParseCost() + scan + action;
    }

    public long actualCredits(StructuredIntent intent, long scannedRows) {
        long scan = (scannedRows + 999) / 1000;
        long action = intent instanceof ActionIntent ? 5 : 0;
        return properties.creditsParseCost() + scan + action;
    }

    public long parseCost() {
        return properties.creditsParseCost();
    }
}
