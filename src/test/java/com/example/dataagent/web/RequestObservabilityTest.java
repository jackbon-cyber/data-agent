package com.example.dataagent.web;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.example.dataagent.store.FeedbackStore;
import com.example.dataagent.demo.DemoData;
import com.example.dataagent.generate.QueryExecutor;
import com.example.dataagent.semantic.SemanticRegistry;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * 请求 ID、审计与限流的对外行为。
 *
 * <p>为什么不只测内部类：这三项都是「对外可见」的约束，
 * 响应头、状态码与落盘文件才是真正的验收点。
 */
class RequestObservabilityTest {

    private static final String TOKEN = "acme-token";

    // 不用 @TempDir：H2 文件库在 Windows 上会留下句柄，导致 JUnit 清理临时目录失败。
    // 改用 target 下的独立目录，清理交给构建。
    private final Path auditDir = Path.of("target", "observability-test",
            java.util.UUID.randomUUID().toString());

    private AnalysisServer server;
    private int port;
    private final HttpClient client = HttpClient.newHttpClient();

    private void start(int permitsPerMinute) throws Exception {
        SemanticRegistry registry = new SemanticRegistry();
        registry.registerObject("search_event", "搜索事件");
        registry.registerColumns("search_event", java.util.List.of("id", "category", "exposure_uv", "click_uv"));
        AnalysisService service = new AnalysisService(registry, new QueryExecutor(DemoData.create()));
        TenantAuth auth = new TenantAuth("acme:" + TOKEN + ",globex:globex-token", null);
        FeedbackStore store = new FeedbackStore(auditDir.resolve("feedback"));
        server = AnalysisServer.create(service, auth, 0, store, new AuditLog(auditDir), new RateLimiter(permitsPerMinute));
        server.start();
        port = server.port();
    }

    @BeforeEach
    void setUp() throws Exception {
        start(100);
    }

    @AfterEach
    void tearDown() {
        server.stop();
    }

    private HttpResponse<String> post(String body, String token, Map<String, String> headers) throws Exception {
        HttpRequest.Builder builder = HttpRequest.newBuilder()
                .uri(URI.create("http://localhost:" + port + "/api/analyze"))
                .header("Content-Type", "application/json");
        if (token != null) {
            builder.header("Authorization", "Bearer " + token);
        }
        headers.forEach(builder::header);
        return client.send(builder.POST(HttpRequest.BodyPublishers.ofString(body)).build(),
                HttpResponse.BodyHandlers.ofString());
    }

    @Test
    void requestIdIsGenerated() throws Exception {
        HttpResponse<String> response = post("{\"question\":\"q\",\"table\":\"search_event\"}", TOKEN, Map.of());
        String requestId = response.headers().firstValue("X-Request-Id").orElse("");
        assertFalse(requestId.isBlank());
    }

    @Test
    void requestIdFromCallerIsEchoed() throws Exception {
        HttpResponse<String> response = post("{\"question\":\"q\",\"table\":\"search_event\"}", TOKEN,
                Map.of("X-Request-Id", "req-1234-abcd"));
        assertEquals("req-1234-abcd", response.headers().firstValue("X-Request-Id").orElse(""));
    }

    @Test
    void auditLogContainsRecordAndNoToken() throws Exception {
        HttpResponse<String> response = post("{\"question\":\"q\",\"table\":\"search_event\"}", TOKEN,
                Map.of("X-Request-Id", "req-audit-0001"));
        assertTrue(response.statusCode() == 200 || response.statusCode() == 400);
        String all = Files.readAllLines(new AuditLog(auditDir).todayFile()).stream()
                .reduce("", (a, b) -> a + b + "\n");
        assertTrue(all.contains("req-audit-0001"), all);
        assertFalse(all.contains(TOKEN), "审计日志不能包含令牌");
        assertFalse(all.contains("Bearer"), "审计日志不能包含授权头原文");
    }

    @Test
    void unauthorizedDoesNotConsumeQuota() throws Exception {
        // 401 不该计入任何租户的额度。
        for (int i = 0; i < 200; i++) {
            post("{}", "wrong-token", Map.of());
        }
        HttpResponse<String> ok = post("{\"question\":\"q\",\"table\":\"search_event\"}", TOKEN, Map.of());
        assertNotEquals(429, ok.statusCode());
    }

    @Test
    void rateLimitedReturns429WithRetryAfter() throws Exception {
        server.stop();
        start(2);
        post("{\"question\":\"q\",\"table\":\"search_event\"}", TOKEN, Map.of());
        post("{\"question\":\"q\",\"table\":\"search_event\"}", TOKEN, Map.of());
        HttpResponse<String> limited = post("{\"question\":\"q\",\"table\":\"search_event\"}", TOKEN, Map.of());
        assertEquals(429, limited.statusCode());
        assertTrue(limited.headers().firstValue("Retry-After").isPresent());
    }

    @Test
    void otherTenantIsNotAffectedByLimit() throws Exception {
        server.stop();
        start(1);
        post("{\"question\":\"q\",\"table\":\"search_event\"}", TOKEN, Map.of());
        assertEquals(429, post("{\"question\":\"q\",\"table\":\"search_event\"}", TOKEN, Map.of()).statusCode());
        // 另一个租户仍有自己的额度。
        assertNotEquals(429,
                post("{\"question\":\"q\",\"table\":\"search_event\"}", "globex-token", Map.of()).statusCode());
    }
}
