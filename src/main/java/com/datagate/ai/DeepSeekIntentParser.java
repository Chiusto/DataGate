package com.datagate.ai;

import com.datagate.config.AiProperties;
import com.datagate.domain.ActionIntent;
import com.datagate.domain.MetricDefinition;
import com.datagate.domain.QueryIntent;
import com.datagate.domain.StructuredIntent;
import com.datagate.domain.TaskCommand;
import com.datagate.exec.ActionTemplate;
import com.datagate.store.EntityDirectoryRepository;
import com.datagate.store.MetricRepository;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientResponseException;

import java.net.http.HttpClient;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@Component
public class DeepSeekIntentParser implements IntentParser {

    private final AiProperties properties;
    private final MetricRepository metricRepository;
    private final EntityDirectoryRepository entityRepository;
    private final ObjectMapper objectMapper;
    private final RestClient restClient;

    public DeepSeekIntentParser(AiProperties properties, MetricRepository metricRepository,
                                EntityDirectoryRepository entityRepository, ObjectMapper objectMapper) {
        this.properties = properties;
        this.metricRepository = metricRepository;
        this.entityRepository = entityRepository;
        this.objectMapper = objectMapper;
        HttpClient httpClient = HttpClient.newBuilder()
                .connectTimeout(Duration.ofMillis(Math.min(3000, properties.timeoutMs())))
                .build();
        JdkClientHttpRequestFactory requestFactory = new JdkClientHttpRequestFactory(httpClient);
        requestFactory.setReadTimeout(Duration.ofMillis(properties.timeoutMs()));
        this.restClient = RestClient.builder()
                .baseUrl(properties.baseUrl())
                .requestFactory(requestFactory)
                .build();
    }

    @Override
    public StructuredIntent parse(TaskCommand command) {
        if (properties.apiKey() == null || properties.apiKey().isBlank()) {
            throw new MalformedAiOutputException("未配置 DEEPSEEK_API_KEY，无法调用 DeepSeek");
        }
        Map<String, Object> request = new LinkedHashMap<>();
        request.put("model", properties.model());
        request.put("temperature", properties.temperature());
        request.put("response_format", Map.of("type", "json_object"));
        request.put("messages", List.of(
                Map.of("role", "system", "content", systemPrompt()),
                Map.of("role", "user", "content", userPrompt(command))
        ));

        String response;
        try {
            response = restClient.post()
                    .uri("/chat/completions")
                    .header(HttpHeaders.AUTHORIZATION, "Bearer " + properties.apiKey())
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(request)
                    .retrieve()
                    .body(String.class);
        } catch (ResourceAccessException exception) {
            throw new AiTimeoutException("DeepSeek 调用超时或网络异常: " + exception.getMessage());
        } catch (RestClientResponseException exception) {
            throw new MalformedAiOutputException("DeepSeek 返回错误状态 " + exception.getStatusCode().value());
        }
        return parseContent(response);
    }

    private StructuredIntent parseContent(String response) {
        if (response == null || response.isBlank()) {
            throw new MalformedAiOutputException("DeepSeek 返回空响应");
        }
        JsonNode root;
        try {
            root = objectMapper.readTree(response);
        } catch (Exception exception) {
            throw new MalformedAiOutputException("DeepSeek 响应不是合法 JSON");
        }
        String content = root.path("choices").path(0).path("message").path("content").asText("");
        if (content.isBlank()) {
            throw new MalformedAiOutputException("DeepSeek 响应缺少 message.content");
        }
        String json = stripFence(content);
        try {
            StructuredIntent intent = objectMapper.readValue(json, StructuredIntent.class);
            if (intent instanceof QueryIntent query && (query.metricCode() == null || query.metricCode().isBlank())) {
                throw new MalformedAiOutputException("DeepSeek 查询意图缺少 metricCode");
            }
            if (intent instanceof ActionIntent action && (action.templateCode() == null || action.templateCode().isBlank())) {
                throw new MalformedAiOutputException("DeepSeek 动作意图缺少 templateCode");
            }
            return intent;
        } catch (MalformedAiOutputException exception) {
            throw exception;
        } catch (Exception exception) {
            throw new MalformedAiOutputException("DeepSeek 输出不符合意图契约: " + exception.getMessage());
        }
    }

    private String stripFence(String content) {
        String trimmed = content.trim();
        if (trimmed.startsWith("```")) {
            trimmed = trimmed.replaceFirst("^```(?:json)?\\s*", "");
            trimmed = trimmed.replaceFirst("\\s*```$", "");
        }
        return trimmed.trim();
    }

    private String systemPrompt() {
        StringBuilder prompt = new StringBuilder();
        prompt.append("你是企业数据管控执行层的意图解析器。只输出一个 JSON 对象，不要输出解释、Markdown 或 SQL。\n");
        prompt.append("可用指标：\n");
        for (MetricDefinition metric : metricRepository.findAll()) {
            prompt.append("- ").append(metric.metricCode()).append(' ')
                    .append(metric.displayName())
                    .append(", 业务域 ").append(metric.domain())
                    .append(", 允许周期 ").append(String.join("/", metric.allowedPeriods()))
                    .append(", 允许维度 ")
                    .append(metric.allowedDimensions().isEmpty() ? "无" : String.join("/", metric.allowedDimensions()))
                    .append(", 币种 ").append(metric.currency())
                    .append('\n');
        }
        prompt.append("可用动作模板：\n");
        for (ActionTemplate template : ActionTemplate.values()) {
            if (template.dangerous()) {
                continue;
            }
            prompt.append("- ").append(template.code())
                    .append(template.requiresConfirmation() ? "（需要人工确认）" : "")
                    .append('\n');
        }
        prompt.append("实体目录：\n");
        entityRepository.findAll().forEach((name, depts) ->
                prompt.append("- ").append(name).append(" -> ").append(String.join("/", depts)).append('\n'));
        prompt.append("""
                输出格式二选一：
                {"kind":"QUERY","metricCode":"...","dimensions":["..."],"filters":{"entity":"..."},"period":"DAY","currency":"CNY","derivedExpression":null,"selectFields":[]}
                {"kind":"ACTION","templateCode":"...","params":{}}
                规则：指标、维度、字段必须来自上面的字典；filters.entity 必须填写实体目录左侧的实体名，不得填写部门代码（如 EAST）；period 必须从该指标的允许周期中选择；dimensions 必须来自该指标的允许维度；不要发明派生计算；不要输出 SQL。
                """);
        return prompt.toString();
    }

    private String userPrompt(TaskCommand command) {
        return "调用方角色: " + command.caller().role()
                + "，部门: " + command.caller().deptId()
                + "，场景: " + command.scene()
                + "。业务意图: " + command.intentText();
    }
}
