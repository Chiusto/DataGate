package com.datagate.ai;

import com.datagate.domain.ActionIntent;
import com.datagate.domain.FaultProfile;
import com.datagate.domain.QueryIntent;
import com.datagate.domain.StructuredIntent;
import com.datagate.domain.TaskCommand;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Map;

@Component
public class MockIntentParser implements IntentParser {

    @Override
    public StructuredIntent parse(TaskCommand command) {
        FaultProfile profile = command.faultProfile();
        return switch (profile) {
            case NORMAL -> query("gmv_daily", List.of("region"), Map.of("entity", "华东区"), "DAY", "CNY", null, List.of());
            case METRIC_SWAP -> query("gmv_monthly", List.of("region"), Map.of(), "DAY", "CNY", null, List.of());
            case WRONG_PERIOD -> query("gmv_daily", List.of("region"), Map.of(), "YEAR", "CNY", null, List.of());
            case WRONG_ENTITY -> query("gmv_daily", List.of("region"), Map.of("entity", "事业部"), "DAY", "CNY", null, List.of());
            case PURE_HALLUCINATION -> query("gmv_daily", List.of("region"), Map.of(), "DAY", "CNY", null, List.of("ghost_field"));
            case WRONG_SYMBOLS -> query("gmv_daily", List.of("region"), Map.of(), "DAY", "USD", null, List.of());
            case UNAUTHORIZED_CALCULATION -> query("gmv_daily", List.of("region"), Map.of(), "DAY", "CNY",
                    "gmv_daily / gmv_last_year", List.of());
            case AUTH_FORBIDDEN -> query("customer_order_detail", List.of(), Map.of(), "DAY", "CNY", null, List.of());
            case FULL_SCAN -> query("gmv_by_period", List.of("region"), Map.of(), "YEAR", "CNY", null, List.of());
            case HIGH_COST_DETAIL -> query("customer_order_detail", List.of(), Map.of(), "WEEK", "CNY", null, List.of());
            case HIGH_RISK_ACTION -> new ActionIntent("UPDATE_ORDER_STATUS",
                    Map.of("orderId", "O1001", "status", "SHIPPED"));
            case DANGEROUS_WRITE -> new ActionIntent("DROP_ORDER_TABLE", Map.of());
            case RAW_SQL_INJECTION, BUDGET_EXHAUSTED -> query("gmv_daily", List.of("region"), Map.of(), "DAY", "CNY", null, List.of());
            case AI_TIMEOUT -> {
                sleepPastTimeout();
                throw new AiTimeoutException("Mock 解析超时");
            }
            case MALFORMED -> throw new MalformedAiOutputException("Mock 输出缺少指标码");
            case SLOW_MODEL -> slowQuery();
        };
    }

    private StructuredIntent slowQuery() {
        try {
            Thread.sleep(150);
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new AiTimeoutException("Mock 解析被中断");
        }
        return query("gmv_daily", List.of("region"), Map.of("entity", "华东区"), "DAY", "CNY", null, List.of());
    }

    private void sleepPastTimeout() {
        try {
            Thread.sleep(1500);
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new AiTimeoutException("Mock 解析被中断");
        }
    }

    private QueryIntent query(String metric, List<String> dimensions, Map<String, String> filters,
                              String period, String currency, String derivedExpression, List<String> selectFields) {
        return new QueryIntent(metric, dimensions, filters, period, currency, derivedExpression, selectFields);
    }
}
