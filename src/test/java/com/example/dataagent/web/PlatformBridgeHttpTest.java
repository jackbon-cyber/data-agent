package com.example.dataagent.web;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.example.dataagent.demo.DemoData;
import com.example.dataagent.demo.DemoOntology;
import com.example.dataagent.feedback.approval.ApprovalLedger;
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
 * 跨平台接入边界的 HTTP 契约测试。
 *
 * <p>为什么必须在 HTTP 层测：agent-platform 与 agentos-platform 消费的是协议形状，
 * 不测序列化与路由就无法发现「契约字段对不上」这类问题。
 */
class PlatformBridgeHttpTest {

    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final String TOKEN = "tenant-a-token";

    @TempDir
    Path tempDir;

    private AnalysisServer server;
    private ApprovalLedger ledger;
    private HttpClient client;
    private String base;

    @BeforeEach
    void startServer() throws IOException {
        SemanticRegistry registry = DemoOntology.build();
        QueryExecutor executor = new QueryExecutor(DemoData.create());
        AnalysisService service =
                new AnalysisService(registry, executor, new IndependentReviewer(executor));
        ledger = new ApprovalLedger();
        int port = freePort();
        // 审批账本与跨平台边界共用同一实例，保证「批准即生效」。
        server = AnalysisServer.createWithSharedLedger(
                service, new TenantAuth("tenant-a:" + TOKEN, null), port,
                new FeedbackStore(tempDir.resolve("feedback")), ledger,
                new AuditLog(tempDir.resolve("audit")), new RateLimiter(60));
        server.start();
        base = "http://localhost:" + port;
        client = HttpClient.newHttpClient();
    }

    @AfterEach
    void stopServer() {
        server.stop();
    }

    @Test
    void sharedLedgerInstanceIsUsedByServer() {
        // 平台桥与本地补丁接口必须读到同一个账本实例，否则「已批准」与「已放行」分叉。
        assertSame(ledger, server.ledger());
    }

    private static int freePort() throws IOException {
        try (ServerSocket socket = new ServerSocket(0)) {
            return socket.getLocalPort();
        }
    }

    private HttpResponse<String> request(String method, String path, String token, String json)
            throws Exception {
        HttpRequest.Builder builder = HttpRequest.newBuilder(URI.create(base + path));
        if (token != null) {
            builder.header("Authorization", "Bearer " + token);
        }
        if (json == null) {
            builder.method(method, HttpRequest.BodyPublishers.noBody());
        } else {
            builder.header("Content-Type", "application/json")
                    .method(method, HttpRequest.BodyPublishers.ofString(json));
        }
        return client.send(builder.build(), HttpResponse.BodyHandlers.ofString());
    }

    @Test
    void judgeMatchesHttpEvalJudgeAdapterContract() throws Exception {
        String sql = "select sum(click_uv) from search_event where is_test_account = 0";
        HttpResponse<String> ok = request("POST", "/api/platform/judge", TOKEN,
                "{\"sampleId\":\"s1\",\"input\":\"q\",\"expected\":\"" + sql + "\",\"actual\":\"" + sql + "\"}");
        assertEquals(200, ok.statusCode());
        JsonNode body = MAPPER.readTree(ok.body());
        assertEquals("case_pass_rate", body.path("metric").asText());
        assertEquals(1.0d, body.path("score").asDouble());
        assertTrue(body.path("passed").asBoolean());
        assertTrue(!body.path("reason").asText().isBlank());

        HttpResponse<String> denied = request("POST", "/api/platform/judge", TOKEN,
                "{\"expected\":\"" + sql + "\",\"actual\":\"delete from search_event\"}");
        assertEquals(200, denied.statusCode());
        assertEquals(false, MAPPER.readTree(denied.body()).path("passed").asBoolean());

        // 片段期望：与 eval-dataset 导出的 mustContainSql 语义一致。
        HttpResponse<String> fragment = request("POST", "/api/platform/judge", TOKEN,
                "{\"expected\":\"is_test_account\",\"actual\":\"" + sql + "\"}");
        assertEquals(200, fragment.statusCode());
        assertEquals(true, MAPPER.readTree(fragment.body()).path("passed").asBoolean());

        // 服务不可用与「判 0 分」必须区分：未鉴权返回 401。
        assertEquals(401, request("POST", "/api/platform/judge", "wrong-token", "{}").statusCode());
    }

    @Test
    void evalDatasetExportsJsonlForFileEvalDatasetAdapter() throws Exception {
        HttpResponse<String> response = request("GET", "/api/platform/eval-dataset", TOKEN, null);
        assertEquals(200, response.statusCode());
        assertTrue(response.headers().firstValue("Content-Type").orElse("").contains("text/plain"));
        String[] lines = response.body().trim().split("\n");
        assertTrue(lines.length > 0);
        JsonNode sample = MAPPER.readTree(lines[0]);
        assertTrue(sample.hasNonNull("id"));
        assertTrue(sample.hasNonNull("input"));
        assertTrue(sample.has("expected"));
        assertTrue(sample.hasNonNull("tag"));
    }

    @Test
    void policyCheckAndSemanticContractsExposeP0P1() throws Exception {
        HttpResponse<String> policy = request("POST", "/api/platform/policy-check", TOKEN,
                "{\"sql\":\"select * from search_event\",\"requiredFilters\":[\"is_test_account = 0\"]}");
        assertEquals(200, policy.statusCode());
        JsonNode decision = MAPPER.readTree(policy.body());
        assertEquals(false, decision.path("allowed").asBoolean());
        assertTrue(decision.path("violations").toString().contains("MISSING_REQUIRED_FILTER"));

        HttpResponse<String> contracts = request("GET", "/api/platform/semantic-contracts", TOKEN, null);
        assertEquals(200, contracts.statusCode());
        assertEquals("tenant-a", MAPPER.readTree(contracts.body()).path("tenant").asText());
        assertTrue(MAPPER.readTree(contracts.body()).path("metrics").size() > 0);
    }

    @Test
    void approvalDecisionIsIdempotentAndUnapprovedStaysIneffective() throws Exception {
        String submit = "{\"outcomeId\":\"case-1\",\"category\":\"gate\",\"description\":\"补充门禁\"}";
        HttpResponse<String> first = request("POST", "/api/platform/approvals", TOKEN, submit);
        assertEquals(200, first.statusCode());
        JsonNode submitted = MAPPER.readTree(first.body());
        assertEquals("PENDING", submitted.path("status").asText());
        assertEquals(1, MAPPER.readTree(request("GET", "/api/platform/approvals", TOKEN, null).body())
                .path("records").size());

        // 重复提交不产生第二条待审记录。
        HttpResponse<String> duplicate = request("POST", "/api/platform/approvals", TOKEN, submit);
        assertEquals(submitted.path("key").asText(), MAPPER.readTree(duplicate.body()).path("key").asText());

        String decision = "{\"outcomeId\":\"case-1\",\"category\":\"gate\",\"action\":\"approve\",\"reviewer\":\"alice\"}";
        HttpResponse<String> approved = request("POST", "/api/platform/approvals/decision", TOKEN, decision);
        assertEquals(200, approved.statusCode());
        assertEquals(true, MAPPER.readTree(approved.body()).path("effective").asBoolean());
        assertEquals(1, ledger.effectiveDescriptions().size());

        // 批准后再提交同键不降级已批准状态。
        request("POST", "/api/platform/approvals", TOKEN, submit);
        assertEquals("APPROVED", MAPPER.readTree(
                request("GET", "/api/platform/approvals", TOKEN, null).body())
                .path("records").get(0).path("status").asText());

        // 重复批准返回 409，不允许静默覆盖审批结论。
        assertEquals(409, request("POST", "/api/platform/approvals/decision", TOKEN, decision).statusCode());
    }

    @Test
    void approvalRejectAndRevokeKeepTraceability() throws Exception {
        request("POST", "/api/platform/approvals", TOKEN,
                "{\"outcomeId\":\"case-2\",\"category\":\"template\",\"description\":\"补充模板\"}");
        HttpResponse<String> rejected = request("POST", "/api/platform/approvals/decision", TOKEN,
                "{\"outcomeId\":\"case-2\",\"category\":\"template\",\"action\":\"reject\",\"reason\":\"误判\"}");
        assertEquals(200, rejected.statusCode());
        assertEquals("REJECTED", MAPPER.readTree(rejected.body()).path("status").asText());
        assertTrue(ledger.effectiveDescriptions().isEmpty());

        request("POST", "/api/platform/approvals", TOKEN,
                "{\"outcomeId\":\"case-3\",\"category\":\"metric\",\"description\":\"补充口径\"}");
        request("POST", "/api/platform/approvals/decision", TOKEN,
                "{\"outcomeId\":\"case-3\",\"category\":\"metric\",\"action\":\"approve\",\"reviewer\":\"bob\"}");
        HttpResponse<String> revoked = request("POST", "/api/platform/approvals/decision", TOKEN,
                "{\"outcomeId\":\"case-3\",\"category\":\"metric\",\"action\":\"revoke\",\"reason\":\"口径变更\"}");
        assertEquals(200, revoked.statusCode());
        assertEquals("REVOKED", MAPPER.readTree(revoked.body()).path("status").asText());
        assertTrue(ledger.effectiveDescriptions().isEmpty());
    }
}
