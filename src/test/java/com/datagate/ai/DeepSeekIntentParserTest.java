package com.datagate.ai;

import com.datagate.config.AiProperties;
import com.datagate.domain.CallerContext;
import com.datagate.domain.FaultProfile;
import com.datagate.domain.MetricDefinition;
import com.datagate.domain.QueryIntent;
import com.datagate.domain.Role;
import com.datagate.domain.StructuredIntent;
import com.datagate.domain.TaskCommand;
import com.datagate.store.EntityDirectoryRepository;
import com.datagate.store.MetricRepository;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class DeepSeekIntentParserTest {

    private static HttpServer server;
    private static int port;
    private static final AtomicReference<String> responseContent = new AtomicReference<>("");
    private static final AtomicReference<String> lastRequestBody = new AtomicReference<>();
    private static final AtomicInteger responseStatus = new AtomicInteger(200);

    private final MetricRepository metricRepository = mock(MetricRepository.class);
    private final EntityDirectoryRepository entityRepository = mock(EntityDirectoryRepository.class);

    @BeforeAll
    static void startServer() throws Exception {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/chat/completions", exchange -> {
            lastRequestBody.set(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            int status = responseStatus.get();
            byte[] body;
            if (status == 200) {
                ObjectNode root = new ObjectMapper().createObjectNode();
                root.putArray("choices").addObject()
                        .putObject("message")
                        .put("role", "assistant")
                        .put("content", responseContent.get());
                body = root.toString().getBytes(StandardCharsets.UTF_8);
            } else {
                body = "{\"error\":\"server error\"}".getBytes(StandardCharsets.UTF_8);
            }
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(status, body.length);
            exchange.getResponseBody().write(body);
            exchange.close();
        });
        server.start();
        port = server.getAddress().getPort();
    }

    @AfterAll
    static void stopServer() {
        if (server != null) {
            server.stop(0);
        }
    }

    @BeforeEach
    void resetServer() {
        responseContent.set("");
        lastRequestBody.set(null);
        responseStatus.set(200);
        MetricDefinition metric = new MetricDefinition("gmv_daily", "日成交额", "TRADE", "DAY",
                Set.of("DAY", "WEEK"), Set.of("region", "dept"),
                Map.of("region", "region", "dept", "dept_id"),
                "CNY", "CNY", Set.of(Role.ANALYST), "SELECT 1", 1000, false);
        when(metricRepository.findAll()).thenReturn(List.of(metric));
        when(entityRepository.findAll()).thenReturn(Map.of("华东区", List.of("EAST")));
    }

    @Test
    void parsesQueryIntentAndSendsGroundedRequest() {
        responseContent.set("""
                {"kind":"QUERY","metricCode":"gmv_daily","dimensions":["region"],
                 "filters":{"entity":"华东区"},"period":"DAY","currency":"CNY",
                 "derivedExpression":null,"selectFields":[]}
                """);

        StructuredIntent intent = parser("test-key").parse(command("查询华东区昨天的日成交额"));

        assertInstanceOf(QueryIntent.class, intent);
        assertEquals("gmv_daily", ((QueryIntent) intent).metricCode());
        assertTrue(lastRequestBody.get().contains("deepseek-chat"));
        assertTrue(lastRequestBody.get().contains("response_format"));
        assertTrue(lastRequestBody.get().contains("gmv_daily"));
        assertTrue(lastRequestBody.get().contains("华东区"));
    }

    @Test
    void stripsMarkdownFence() {
        responseContent.set("""
                ```json
                {"kind":"QUERY","metricCode":"gmv_daily","dimensions":[],
                 "filters":{},"period":"DAY","currency":"CNY",
                 "derivedExpression":null,"selectFields":[]}
                ```
                """);

        StructuredIntent intent = parser("test-key").parse(command("查询成交额"));

        assertInstanceOf(QueryIntent.class, intent);
    }

    @Test
    void malformedContentThrows() {
        responseContent.set("这不是 JSON");
        assertThrows(MalformedAiOutputException.class,
                () -> parser("test-key").parse(command("查询成交额")));
    }

    @Test
    void missingApiKeyFailsBeforeHttp() {
        assertThrows(MalformedAiOutputException.class,
                () -> parser("").parse(command("查询成交额")));
        assertEquals(null, lastRequestBody.get());
    }

    @Test
    void serverErrorThrows() {
        responseStatus.set(500);
        assertThrows(MalformedAiOutputException.class,
                () -> parser("test-key").parse(command("查询成交额")));
    }

    private DeepSeekIntentParser parser(String apiKey) {
        AiProperties properties = new AiProperties("deepseek", "http://127.0.0.1:" + port,
                apiKey, "deepseek-chat", 3000, 0.0);
        return new DeepSeekIntentParser(properties, metricRepository, entityRepository, new ObjectMapper());
    }

    private TaskCommand command(String intent) {
        return new TaskCommand(UUID.randomUUID().toString(),
                new CallerContext("u-test", Role.ANALYST, "EAST"), "BI_QUERY", intent, FaultProfile.NORMAL);
    }
}
