package com.datagate.guard;

import com.datagate.domain.ActionIntent;
import com.datagate.domain.MetricDefinition;
import com.datagate.domain.QueryIntent;
import com.datagate.domain.RiskDecision;
import com.datagate.domain.StructuredIntent;
import com.datagate.domain.FailureCategory;
import com.datagate.exec.ActionTemplate;
import com.datagate.config.DataGateProperties;
import com.datagate.store.MetricRepository;
import org.springframework.stereotype.Component;

@Component
public class RiskEvaluator {

    private final DataGateProperties properties;
    private final MetricRepository metricRepository;

    public RiskEvaluator(DataGateProperties properties, MetricRepository metricRepository) {
        this.properties = properties;
        this.metricRepository = metricRepository;
    }

    public RiskDecision evaluate(StructuredIntent intent, long estimatedRows) {
        if (intent instanceof QueryIntent query) {
            return evaluateQuery(query, estimatedRows);
        }
        return evaluateAction((ActionIntent) intent);
    }

    private RiskDecision evaluateQuery(QueryIntent intent, long estimatedRows) {
        if (estimatedRows > properties.scanHardLimit()) {
            return RiskDecision.block(FailureCategory.DANGEROUS_OP_BLOCKED,
                    "预估扫描行数 " + estimatedRows + " 超过硬上限 " + properties.scanHardLimit());
        }
        MetricDefinition metric = metricRepository.findByCode(intent.metricCode()).orElse(null);
        boolean sensitive = metric != null && metric.sensitive();
        if (sensitive && estimatedRows > properties.detailExportThreshold()) {
            return RiskDecision.suspend("敏感明细预估 " + estimatedRows + " 行，超过导出阈值 "
                    + properties.detailExportThreshold());
        }
        if (estimatedRows > properties.scanSoftLimit()) {
            return RiskDecision.suspend("预估扫描行数 " + estimatedRows + " 超过软阈值 "
                    + properties.scanSoftLimit());
        }
        return RiskDecision.allow();
    }

    private RiskDecision evaluateAction(ActionIntent intent) {
        ActionTemplate template = ActionTemplate.byCode(intent.templateCode()).orElse(null);
        if (template == null) {
            return RiskDecision.block(FailureCategory.PURE_HALLUCINATION, "未登记动作模板");
        }
        if (template.dangerous()) {
            return RiskDecision.block(FailureCategory.DANGEROUS_OP_BLOCKED, "破坏性动作");
        }
        if (template.requiresConfirmation()) {
            return RiskDecision.suspend("动作 " + template.code() + " 需要人工确认");
        }
        return RiskDecision.allow();
    }
}
