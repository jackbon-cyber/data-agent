package com.example.dataagent.web;

import static org.junit.jupiter.api.Assertions.assertEquals;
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
import java.nio.file.Path;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * HTTP 层联调：真的起服务、真的发请求。
 *
 * <p>为什么必须在这一层测：前端只通过 HTTP 与后端交互，
 * 只测 Service 无法发现路由、鉴权、序列化与静态资源的问题。
 */
class HttpApiTest {

    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final String TENANT = "tenant-a";
    private static final String TOKEN = "tenant-a-token";

    @TempDir
    Path tempDir;

    private AnalysisServer server;
    private HttpClient client;
    private String base;

    @BeforeEach
    void startServer() throws IOException {
        // 演示本体必须注册到请求实际使用的租户下，否则线上请求读不到任何指标。
        SemanticRegistry registry = DemoOntology.build(TENANT);
        QueryExecutor executor = new QueryExecutor(DemoData.create());
        AnalysisService service =
                new AnalysisService(registry, executor, new IndependentReviewer(executor));
        int port = freePort();
        server = AnalysisServer.createDefault(
                service, new TenantAuth(TENANT + ":" + TOKEN, null), port,
                new FeedbackStore(tempDir.resolve("feedback")));
        server.start();
        base = "http://localhost:" + port;
        client = HttpClient.newHttpClient();
    }

    @AfterEach
    void stopServer() {
        server.stop();
    }

    /** 取一个当前空闲的端口，避免测试之间抢占。 */
    private static int freePort() throws IOException {
        try (ServerSocket socket = new ServerSocket(0)) {
            return socket.getLocalPort();
        }
    }

    private HttpResponse<String> get(String path, String token) throws Exception {
        HttpRequest.Builder builder = HttpRequest.newBuilder(URI.create(base + path)).GET();
        if (token != null) {
            builder.header("Authorization", "Bearer " + token);
        }
        return client.send(builder.build(), HttpResponse.BodyHandlers.ofString());
    }

    private HttpResponse<String> post(String path, String token, String json) throws Exception {
        HttpRequest.Builder builder = HttpRequest.newBuilder(URI.create(base + path))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(json));
        if (token != null) {
            builder.header("Authorization", "Bearer " + token);
        }
        return client.send(builder.build(), HttpResponse.BodyHandlers.ofString());
    }

    @Test
    void indexPageIsServed() throws Exception {
        HttpResponse<String> response = get("/", null);
        assertEquals(200, response.statusCode());
        assertTrue(response.body().contains("<html"), "首页应当返回 HTML");
    }

    @Test
    void frontendAssetsAreServedWithCorrectType() throws Exception {
        HttpResponse<String> js = get("/app.js", null);
        assertEquals(200, js.statusCode());
        assertTrue(js.headers().firstValue("Content-Type").orElse("").contains("javascript"));

        HttpResponse<String> css = get("/app.css", null);
        assertEquals(200, css.statusCode());
        assertTrue(css.headers().firstValue("Content-Type").orElse("").contains("text/css"));
    }

    @Test
    void directoryTraversalIsBlocked() throws Exception {
        // 静态目录之外的文件一个都不能读到。
        HttpResponse<String> response = get("/../pom.xml", null);
        assertEquals(404, response.statusCode());
    }

    @Test
    void ontologyIsServed() throws Exception {
        HttpResponse<String> response = get("/api/ontology", TOKEN);
        assertEquals(200, response.statusCode());
        JsonNode metrics = MAPPER.readTree(response.body());
        assertTrue(metrics.size() > 0, "应当返回指标列表");
    }

    @Test
    void ontologyIsRejectedWithoutToken() throws Exception {
        // 元数据也是租户数据：未鉴权不得返回任何口径名。
        HttpResponse<String> response = get("/api/ontology", null);
        assertEquals(401, response.statusCode());
    }

    @Test
    void analyzeIsRejectedWithoutToken() throws Exception {
        HttpResponse<String> response = post("/api/analyze", null, "{\"question\":\"有效点击率\"}");
        assertEquals(401, response.statusCode());
    }

    @Test
    void analyzeIsRejectedWithWrongToken() throws Exception {
        HttpResponse<String> response = post("/api/analyze", "wrong", "{\"question\":\"有效点击率\"}");
        assertEquals(401, response.statusCode());
    }

    @Test
    void analyzeIsRejectedWithWrongMethod() throws Exception {
        HttpResponse<String> response = get("/api/analyze", TOKEN);
        assertEquals(405, response.statusCode());
    }

    @Test
    void analyzeReturnsTrustworthyPayload() throws Exception {
        HttpResponse<String> response = post("/api/analyze", TOKEN,
                "{\"question\":\"有效点击率为什么下降\",\"metric\":\"有效点击率\","
                        + "\"table\":\"search_event\",\"dimension\":\"category\"}");
        assertEquals(200, response.statusCode());
        JsonNode body = MAPPER.readTree(response.body());
        assertTrue(body.has("sql"), "响应应包含 SQL");
        assertTrue(body.has("verdict"), "响应应包含复核判定");
        assertTrue(body.get("trajectory").size() > 0, "响应应包含执行轨迹");
    }

    @Test
    void unknownMetricReturnsBadRequestNotServerError() throws Exception {
        // 未知指标必须明确报 400，而不是 500 或静默降级。
        HttpResponse<String> response = post("/api/analyze", TOKEN,
                "{\"question\":\"随便问问\",\"metric\":\"不存在的指标\",\"table\":\"search_event\"}");
        assertEquals(400, response.statusCode());
        assertTrue(MAPPER.readTree(response.body()).has("error"));
    }

    @Test
    void patchesRequireAuthentication() throws Exception {
        assertEquals(401, get("/api/patches", null).statusCode());
        assertEquals(401, get("/api/patches", "wrong").statusCode());
    }

    @Test
    void patchesListStartsEmptyForTenant() throws Exception {
        HttpResponse<String> response = get("/api/patches", TOKEN);
        assertEquals(200, response.statusCode());
        assertEquals(0, MAPPER.readTree(response.body()).size());
    }

    @Test
    void approvingUnknownPatchIsRejected() throws Exception {
        HttpResponse<String> response = post("/api/patches", TOKEN, "{\"id\":999,\"action\":\"approve\"}");
        assertEquals(400, response.statusCode());
    }

    @Test
    void unknownPathIsNotFound() throws Exception {
        assertEquals(404, get("/no-such-page", null).statusCode());
    }
}
