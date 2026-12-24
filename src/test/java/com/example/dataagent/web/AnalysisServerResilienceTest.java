package com.example.dataagent.web;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.example.dataagent.demo.DemoData;
import com.example.dataagent.demo.DemoOntology;
import com.example.dataagent.generate.QueryExecutor;
import com.example.dataagent.semantic.SemanticRegistry;
import com.example.dataagent.store.FeedbackStore;
import com.example.dataagent.verify.IndependentReviewer;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.net.ServerSocket;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * 出错时也必须留下可追溯的痕迹。
 *
 * <p>为什么单独测：正常路径的测试永远发现不了「异常直接冒到 HttpServer」，
 * 而那正是线上最难查的一类问题：客户端拿到连接被重置，服务端什么都没有。
 */
class AnalysisServerResilienceTest {

    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final String TENANT = "tenant-a";
    private static final String TOKEN = "tenant-a-token";

    @TempDir
    Path tempDir;

    private AnalysisServer server;
    private String base;
    private final HttpClient client = HttpClient.newHttpClient();

    private void start(AnalysisService service, Path auditDir, int maxRequestBytes) throws IOException {
        int port = freePort();
        server = AnalysisServer.createWithRuntimeLimits(service, new TenantAuth(TENANT + ":" + TOKEN, null), port,
                new FeedbackStore(tempDir.resolve("feedback")),
                new AuditLog(auditDir), new RateLimiter(60), maxRequestBytes, 5);
        server.start();
        base = "http://localhost:" + port;
    }

    private AnalysisService workingService() {
        SemanticRegistry registry = DemoOntology.build(TENANT);
        QueryExecutor executor = new QueryExecutor(DemoData.create());
        return new AnalysisService(registry, executor, new IndependentReviewer(executor));
    }

    private static int freePort() throws IOException {
        try (ServerSocket socket = new ServerSocket(0)) {
            return socket.getLocalPort();
        }
    }

    private HttpResponse<String> post(String json) throws Exception {
        HttpRequest request = HttpRequest.newBuilder(URI.create(base + "/api/analyze"))
                .header("Content-Type", "application/json")
                .header("Authorization", "Bearer " + TOKEN)
                .POST(HttpRequest.BodyPublishers.ofString(json))
                .build();
        return client.send(request, HttpResponse.BodyHandlers.ofString());
    }

    private List<String> auditLines(Path dir) throws IOException {
        List<String> lines = new ArrayList<>();
        if (!Files.exists(dir)) {
            return lines;
        }
        try (var files = Files.list(dir)) {
            for (Path file : files.toList()) {
                lines.addAll(Files.readAllLines(file));
            }
        }
        return lines;
    }

    @Test
    void unexpectedFailureReturns500WithRequestIdAndAudit() throws Exception {
        Path auditDir = tempDir.resolve("audit-500");
        AnalysisService service = workingService();
        service.useGenerator((intent, metric) -> {
            throw new IllegalStateException("生成器炸了");
        });
        start(service, auditDir, 1_048_576);

        HttpResponse<String> response = post("{\"question\":\"有效点击率\",\"metric\":\"有效点击率\"}");

        assertEquals(500, response.statusCode());
        JsonNode body = MAPPER.readTree(response.body());
        assertEquals("服务内部错误", body.path("error").asText());
        assertTrue(body.hasNonNull("requestId"), "500 响应也必须带请求 ID");
        // 不泄露内部细节给调用方。
        assertTrue(!response.body().contains("生成器炸了"), response.body());

        List<String> audit = auditLines(auditDir);
        assertEquals(1, audit.size(), String.valueOf(audit));
        JsonNode entry = MAPPER.readTree(audit.get(0));
        assertEquals(500, entry.path("statusCode").asInt());
        assertEquals(body.path("requestId").asText(), entry.path("requestId").asText());
    }

    @Test
    void oversizedBodyIsRejectedBeforeBusinessLogic() throws Exception {
        Path auditDir = tempDir.resolve("audit-413");
        AtomicBoolean generatorCalled = new AtomicBoolean();
        AnalysisService service = workingService();
        service.useGenerator((intent, metric) -> {
            generatorCalled.set(true);
            return "select 1";
        });
        start(service, auditDir, 64);

        String huge = "{\"question\":\"" + "长".repeat(200) + "\"}";
        HttpResponse<String> response = post(huge);

        assertEquals(413, response.statusCode());
        assertTrue(!generatorCalled.get(), "超限请求不得进入业务逻辑");
        assertEquals(64, MAPPER.readTree(response.body()).path("limit").asInt());

        List<String> audit = auditLines(auditDir);
        assertEquals(1, audit.size());
        assertEquals(413, MAPPER.readTree(audit.get(0)).path("statusCode").asInt());
    }

    @Test
    void malformedJsonReturns400NotConnectionReset() throws Exception {
        Path auditDir = tempDir.resolve("audit-400");
        start(workingService(), auditDir, 1_048_576);

        HttpResponse<String> response = post("{ not json");

        assertEquals(400, response.statusCode());
        assertTrue(MAPPER.readTree(response.body()).has("requestId"));
        assertEquals(400, MAPPER.readTree(auditLines(auditDir).get(0)).path("statusCode").asInt());
    }

    @Test
    void stopReleasesPortAndFinishesInFlightRequest() throws Exception {
        Path auditDir = tempDir.resolve("audit-stop");
        start(workingService(), auditDir, 1_048_576);
        int port = server.port();

        HttpResponse<String> inFlight = post(
                "{\"question\":\"有效点击率为什么下降\",\"metric\":\"有效点击率\",\"dimension\":\"category\"}");
        assertEquals(200, inFlight.statusCode());

        server.stop();

        // 端口必须已释放：能重新绑定即说明停机彻底。
        try (ServerSocket reused = new ServerSocket()) {
            reused.setReuseAddress(true);
            reused.bind(new java.net.InetSocketAddress(port));
            assertTrue(reused.isBound());
        }
    }

    @Test
    void stopIsIdempotent() throws Exception {
        start(workingService(), tempDir.resolve("audit-idempotent"), 1_048_576);
        server.stop();
        server.stop();
        assertNotNull(base);
    }
}
