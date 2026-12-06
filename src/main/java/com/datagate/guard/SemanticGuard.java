package com.datagate.guard;

import com.datagate.domain.ActionIntent;
import com.datagate.domain.CallerContext;
import com.datagate.domain.FailureCategory;
import com.datagate.domain.MetricDefinition;
import com.datagate.domain.QueryIntent;
import com.datagate.domain.StructuredIntent;
import com.datagate.exec.ActionTemplate;
import com.datagate.store.EntityDirectoryRepository;
import com.datagate.store.MetricRepository;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.stream.Collectors;

@Component
public class SemanticGuard {

    private final MetricRepository metricRepository;
    private final EntityDirectoryRepository entityRepository;

    public SemanticGuard(MetricRepository metricRepository, EntityDirectoryRepository entityRepository) {
        this.metricRepository = metricRepository;
        this.entityRepository = entityRepository;
    }

    public GuardResult check(StructuredIntent intent, CallerContext caller) {
        if (intent instanceof QueryIntent query) {
            return checkQuery(query, caller);
        }
        if (intent instanceof ActionIntent action) {
            return checkAction(action, caller);
        }
        return GuardResult.fail(FailureCategory.AI_TIMEOUT_OR_MALFORMED, "无法识别的意图类型");
    }

    private GuardResult checkQuery(QueryIntent intent, CallerContext caller) {
        MetricDefinition metric = metricRepository.findByCode(intent.metricCode()).orElse(null);
        if (metric == null) {
            String candidates = metricRepository.findAll().stream()
                    .map(MetricDefinition::metricCode)
                    .collect(Collectors.joining(", "));
            return GuardResult.fail(FailureCategory.METRIC_SWAP,
                    "未登记指标 " + intent.metricCode() + "，候选指标: " + candidates);
        }
        if (intent.period() == null || !metric.allowedPeriods().contains(intent.period().toUpperCase(Locale.ROOT))) {
            return GuardResult.fail(FailureCategory.WRONG_PERIOD,
                    "指标 " + metric.metricCode() + " 允许周期为 " + metric.allowedPeriods());
        }
        Set<String> dimensions = intent.dimensions().stream()
                .map(value -> value.toLowerCase(Locale.ROOT))
                .collect(Collectors.toSet());
        if (!metric.allowedDimensions().containsAll(dimensions)) {
            return GuardResult.fail(FailureCategory.METRIC_SWAP,
                    "指标 " + metric.metricCode() + " 允许维度为 " + metric.allowedDimensions());
        }
        if (metric.currency().equalsIgnoreCase("NONE")) {
            if (intent.currency() != null && !intent.currency().equalsIgnoreCase("NONE")) {
                return GuardResult.fail(FailureCategory.WRONG_SYMBOLS, "该指标无量纲，不接受币种 " + intent.currency());
            }
        } else if (intent.currency() == null || !intent.currency().equalsIgnoreCase(metric.currency())) {
            return GuardResult.fail(FailureCategory.WRONG_SYMBOLS,
                    "指标 " + metric.metricCode() + " 币种为 " + metric.currency() + "，收到 " + intent.currency());
        }
        if (intent.derivedExpression() != null && !intent.derivedExpression().isBlank()) {
            return GuardResult.fail(FailureCategory.UNAUTHORIZED_CALCULATION,
                    "未登记派生计算: " + intent.derivedExpression());
        }
        Set<String> allowedFields = new java.util.HashSet<>(metric.dimensionColumns().keySet());
        allowedFields.add("metric_value");
        for (String field : intent.selectFields()) {
            if (!allowedFields.contains(field)) {
                return GuardResult.fail(FailureCategory.PURE_HALLUCINATION, "字段不存在于指标定义: " + field);
            }
        }
        String deptFilter = intent.filter("deptId");
        if (deptFilter != null && !deptFilter.equals(caller.deptId())) {
            return GuardResult.fail(FailureCategory.AUTH_FORBIDDEN, "跨部门访问被拒绝");
        }
        String entity = intent.filter("entity");
        if (entity != null && !entity.isBlank()) {
            List<String> deptIds = entityRepository.findDeptIdsByEntityName(entity);
            if (deptIds.size() != 1) {
                return GuardResult.fail(FailureCategory.WRONG_ENTITY, "实体 " + entity + " 匹配到 " + deptIds.size() + " 个部门");
            }
            if (!deptIds.get(0).equals(caller.deptId())) {
                return GuardResult.fail(FailureCategory.AUTH_FORBIDDEN, "无权访问实体 " + entity + " 的数据");
            }
        }
        if (!metric.allowedRoles().contains(caller.role())) {
            return GuardResult.fail(FailureCategory.AUTH_FORBIDDEN,
                    "角色 " + caller.role() + " 无权查询指标 " + metric.metricCode());
        }
        return GuardResult.pass();
    }

    private GuardResult checkAction(ActionIntent intent, CallerContext caller) {
        ActionTemplate template = ActionTemplate.byCode(intent.templateCode()).orElse(null);
        if (template == null) {
            return GuardResult.fail(FailureCategory.PURE_HALLUCINATION, "未登记动作模板: " + intent.templateCode());
        }
        if (template.dangerous()) {
            return GuardResult.fail(FailureCategory.DANGEROUS_OP_BLOCKED, "动作模板被标记为破坏性操作: " + template.code());
        }
        if (!template.allowedRoles().contains(caller.role())) {
            return GuardResult.fail(FailureCategory.AUTH_FORBIDDEN,
                    "角色 " + caller.role() + " 无权执行动作 " + template.code());
        }
        return GuardResult.pass();
    }
}
