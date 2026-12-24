package com.example.dataagent.web;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.example.dataagent.demo.DemoData;
import com.example.dataagent.generate.QueryExecutor;
import com.example.dataagent.semantic.SemanticRegistry;
import com.example.dataagent.store.FeedbackStore;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

/**
 * 探针与指标端点的对外行为。
 *
 * <p>为什么不只测内部类：真正的验收点是「依赖坏了以后容器会不会被误重启」，
 * 那必须通过真实的 HTTP 请求观察。
 */
class OperationalEndpointsTest {

    private final Path workDir = Path.of("target", "ops-endpoints-test",
            java.util.UUID.randomUUID().toString());
    private final HttpClient client = HttpClient.newHttpClient();
    private AnalysisServer server;

    private void start(SemanticRegistry registry, QueryExecutor executor) throws Exception {
        AnalysisService service = new AnalysisService(registry, executor);
        server = AnalysisServer.create(service, new TenantAuth("acme:acme-token", null), 0,
                new FeedbackStore(workDir.resolve("feedback")),
                new AuditLog(workDir.resolve("audit")),
                new RateLimiter(100));
        server.start();
    }

    private SemanticRegistry healthyRegistry() {
        SemanticRegistry registry = new SemanticRegistry();
        registry.registerObject("search_event", "搜索事件");
        registry.registerColumns("search_event", List.of("id", "category"));
        return registry;
    }

    @AfterEach
    void tearDown() {
        if (server != null) {
            server.stop();
        }
    }

    private HttpResponse<String> get(String path) throws Exception {
        return client.send(HttpRequest.newBuilder()
                .uri(URI.create("http://localhost:" + server.port() + path)).GET().build(),
                HttpResponse.BodyHandlers.ofString());
    }

    @Test
    void healthzIsAliveEvenWhenOntologyIsEmpty() throws Exception {
        // 本体为空 = 业务不可用，但进程是活的：存活探针必须仍然 200。
        start(new SemanticRegistry(), new QueryExecutor(DemoData.create()));
        assertEquals(200, get("/healthz").statusCode());
    }

    @Test
    void readyIs503WhenOntologyIsEmpty() throws Exception {
        start(new SemanticRegistry(), new QueryExecutor(DemoData.create()));
        HttpResponse<String> response = get("/ready");
        assertEquals(503, response.statusCode());
        assertTrue(response.body().contains("ontology"), response.body());
        assertTrue(response.body().contains("down"), response.body());
    }

    @Test
    void readyIs200WhenDependenciesAreUp() throws Exception {
        start(healthyRegistry(), new QueryExecutor(DemoData.create()));
        HttpResponse<String> response = get("/ready");
        assertEquals(200, response.statusCode(), response.body());
        assertTrue(response.body().contains("\"ready\":true"), response.body());
    }

    @Test
    void probesDoNotRequireAuthentication() throws Exception {
        start(healthyRegistry(), new QueryExecutor(DemoData.create()));
        assertEquals(200, get("/healthz").statusCode());
        assertEquals(200, get("/ready").statusCode());
        assertEquals(200, get("/metrics").statusCode());
    }

    @Test
    void ontologyEndpointIsStillAuthenticated() throws Exception {
        // 探针搬走之后，本体接口必须恢复为「需要鉴权」的业务接口。
        start(healthyRegistry(), new QueryExecutor(DemoData.create()));
        assertEquals(401, get("/api/ontology").statusCode());
    }

    @Test
    void traceparentIsEchoedAndInvalidHeaderIgnored() throws Exception {
        start(healthyRegistry(), new QueryExecutor(DemoData.create()));
        String valid = "00-4bf92f3577b34da6a3ce929d0e0e4736-00f067aa0ba902b7-01";

        HttpResponse<String> echoed = post("{\"question\":\"q\",\"table\":\"search_event\"}",
                "acme-token", java.util.Map.of(TraceContext.HEADER, valid));
        assertTrue(echoed.headers().firstValue(TraceContext.HEADER).orElse("").contains(
                "4bf92f3577b34da6a3ce929d0e0e4736"), "合法 traceparent 的 trace ID 必须被复用");

        HttpResponse<String> ignored = post("{\"question\":\"q\",\"table\":\"search_event\"}",
                "acme-token", java.util.Map.of(TraceContext.HEADER, "not-a-traceparent"));
        assertEquals(200, ignored.statusCode(), "非法 traceparent 不得导致请求失败");
        assertTrue(ignored.headers().firstValue(TraceContext.HEADER).orElse("").startsWith("00-"),
                "非法头必须被忽略并重新生成");
    }

    private HttpResponse<String> post(String body, String token, java.util.Map<String, String> headers)
            throws Exception {
        HttpRequest.Builder builder = HttpRequest.newBuilder()
                .uri(URI.create("http://localhost:" + server.port() + "/api/analyze"))
                .header("Authorization", "Bearer " + token)
                .header("Content-Type", "application/json");
        headers.forEach(builder::header);
        return client.send(builder.POST(HttpRequest.BodyPublishers.ofString(body)).build(),
                HttpResponse.BodyHandlers.ofString());
    }

    @Test
    void metricsExposeRequestCountsAfterTraffic() throws Exception {
        start(healthyRegistry(), new QueryExecutor(DemoData.create()));
        client.send(HttpRequest.newBuilder()
                        .uri(URI.create("http://localhost:" + server.port() + "/api/analyze"))
                        .header("Authorization", "Bearer acme-token")
                        .header("Content-Type", "application/json")
                        .POST(HttpRequest.BodyPublishers.ofString("{\"question\":\"q\",\"table\":\"search_event\"}"))
                        .build(),
                HttpResponse.BodyHandlers.ofString());

        String metrics = get("/metrics").body();
        assertTrue(metrics.contains("dataagent_requests_total"), metrics);
        assertTrue(metrics.contains("dataagent_request_duration_millis_count"), metrics);
        // 指标端点不需要鉴权，因此绝不能泄露业务数据。
        assertFalse(metrics.contains("acme-token"), metrics);
    }
}
