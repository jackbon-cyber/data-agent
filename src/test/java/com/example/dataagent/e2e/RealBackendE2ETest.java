package com.example.dataagent.e2e;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.example.dataagent.demo.DemoData;
import com.example.dataagent.demo.DemoOntology;
import com.example.dataagent.generate.QueryExecutor;
import com.example.dataagent.semantic.SemanticRegistry;
import com.example.dataagent.store.DataSources;
import com.example.dataagent.store.FeedbackStore;
import com.example.dataagent.verify.IndependentReviewer;
import com.example.dataagent.web.AnalysisServer;
import com.example.dataagent.web.AnalysisService;
import com.example.dataagent.web.TenantAuth;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.net.ServerSocket;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Path;
import javax.sql.DataSource;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.io.TempDir;

/**
 * 真实环境端到端：真实 PostgreSQL 存储 + 真实 HTTP 端口 + 语义底座全链路。
 *
 * <p>与 {@code EndToEndTest} 的区别：那个在同进程内直接调类、用 H2 内存库；
 * 这个真的连数据库、真的发 HTTP 请求。没有数据库时跳过，而不是假装通过。
 */
@EnabledIfEnvironmentVariable(named = "TEST_PG_URL", matches = ".+")
class RealBackendE2ETest {

    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final String E2E_TENANT = "e2e";
    private static final String TOKEN = "e2e-token";

    @TempDir
    Path tempDir;

    private AnalysisServer server;
    private HttpClient client;
    private String base;
    private DataSource dataSource;
    private com.example.dataagent.web.AuditLog auditLog;

    @BeforeEach
    void start() throws IOException {
        // 真实数据库：连接池指向 Postgres，而不是内存库。
        dataSource = DataSources.pooled(
                DataSources.Kind.POSTGRESQL,
                System.getenv("TEST_PG_URL"),
                System.getenv().getOrDefault("TEST_PG_USER", "postgres"),
                System.getenv().getOrDefault("TEST_PG_PASSWORD", "postgres"),
                5);
        DataSource demo = DemoData.load(dataSource);

        // 元数据必须注册到请求实际使用的租户下：演示本体默认只在 default 租户。
        SemanticRegistry registry = DemoOntology.build(E2E_TENANT);
        QueryExecutor executor = new QueryExecutor(demo);
        AnalysisService service =
                new AnalysisService(registry, executor, new IndependentReviewer(executor));

        int port = freePort();
        auditLog = new com.example.dataagent.web.AuditLog(tempDir.resolve("audit"));
        server = AnalysisServer.create(
                service, new TenantAuth(E2E_TENANT + ":" + TOKEN, null), port,
                new FeedbackStore(tempDir.resolve("feedback")), auditLog,
                new com.example.dataagent.web.RateLimiter(1000));
        server.start();
        base = "http://localhost:" + port;
        client = HttpClient.newHttpClient();
    }

    @AfterEach
    void stop() {
        server.stop();
    }

    private static int freePort() throws IOException {
        try (ServerSocket socket = new ServerSocket(0)) {
            return socket.getLocalPort();
        }
    }

    private HttpResponse<String> post(String path, String json) throws Exception {
        return client.send(HttpRequest.newBuilder(URI.create(base + path))
                .header("Content-Type", "application/json")
                .header("Authorization", "Bearer " + TOKEN)
                .POST(HttpRequest.BodyPublishers.ofString(json))
                .build(), HttpResponse.BodyHandlers.ofString());
    }

    private HttpResponse<String> get(String path) throws Exception {
        return client.send(HttpRequest.newBuilder(URI.create(base + path))
                .header("Authorization", "Bearer " + TOKEN).GET().build(),
                HttpResponse.BodyHandlers.ofString());
    }

    @Test
    void databaseReallyIsPostgres() throws Exception {
        // 先证明「真实」：如果连的是 H2，后面的断言就没有意义。
        try (var connection = dataSource.getConnection()) {
            String product = connection.getMetaData().getDatabaseProductName();
            assertTrue(product.toLowerCase().contains("postgresql"), "实际数据库：" + product);
        }
    }

    @Test
    void analysisRunsAgainstRealDatabaseOverRealHttp() throws Exception {
        HttpResponse<String> response = post("/api/analyze",
                "{\"question\":\"有效点击率为什么下降\",\"metric\":\"有效点击率\","
                        + "\"table\":\"search_event\",\"dimension\":\"category\"}");
        assertEquals(200, response.statusCode(), response.body());
        JsonNode body = MAPPER.readTree(response.body());
        assertTrue(body.get("rows").size() > 0, "真实数据库上应当有数据：" + response.body());
        assertTrue(body.has("verdict"));
        assertTrue(body.get("trajectory").size() > 0);
    }

    @Test
    void manufacturingScenarioWorksOnRealDatabase() throws Exception {
        HttpResponse<String> response = post("/api/analyze",
                "{\"question\":\"不良率为什么上升\",\"metric\":\"不良率\","
                        + "\"table\":\"line_output\",\"dimension\":\"line_id\"}");
        assertEquals(200, response.statusCode(), response.body());
        JsonNode body = MAPPER.readTree(response.body());
        assertTrue(body.get("rows").size() > 0, response.body());
    }

    @Test
    void requestIsAuditableAndStructured() throws Exception {
        HttpResponse<String> response = post("/api/analyze",
                "{\"question\":\"有效点击率为什么下降\",\"metric\":\"有效点击率\","
                        + "\"table\":\"search_event\",\"dimension\":\"category\"}");
        assertEquals(200, response.statusCode(), response.body());

        // 请求 ID 必须可见，并且审计里能用它找到这条记录。
        String requestId = response.headers().firstValue("X-Request-Id").orElse("");
        assertFalse(requestId.isBlank(), "响应必须带请求 ID");
        String audit = java.nio.file.Files.readString(auditLog.todayFile());
        assertTrue(audit.contains(requestId), "审计日志必须包含该请求 ID");
        assertFalse(audit.contains(TOKEN), "审计日志不得包含令牌");

        // 结构化结论：口径与数值都要有。
        JsonNode body = MAPPER.readTree(response.body());
        assertEquals("EXPLICIT", body.path("intentSource").asText());
        assertTrue(body.has("draftConclusion"));
    }

    @Test
    void patchFlowPersistsAcrossRequests() throws Exception {
        // 真实存储：写入后换一个请求还能读到。
        FeedbackStore store = new FeedbackStore(tempDir.resolve("feedback"));
        store.savePatch("e2e", com.example.dataagent.feedback.RulePatch.pending(
                "有效点击率", "补充异常流量过滤", "来源：端到端测试"));
        long id = store.loadAllPatches("e2e").get(0).id();

        HttpResponse<String> approved = post("/api/patches",
                "{\"id\":" + id + ",\"action\":\"approve\"}");
        assertEquals(200, approved.statusCode(), approved.body());
        assertEquals(1, store.loadApprovedPatches("e2e").size());

        JsonNode listed = MAPPER.readTree(get("/api/patches").body());
        assertFalse(listed.isEmpty(), "审批后列表不应为空");
    }
}
