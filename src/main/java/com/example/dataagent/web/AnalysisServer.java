package com.example.dataagent.web;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.example.dataagent.feedback.approval.ApprovalLedger;
import com.example.dataagent.policy.AstDataAccessPolicy;
import com.example.dataagent.policy.DataAccessPolicy;
import com.example.dataagent.store.FeedbackStore;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.Executors;

/**
 * HTTP 入口：分析接口（需鉴权）与静态前端。
 *
 * <p>为什么不用 Spring：本项目的重点是门禁与复核的判定逻辑，
 * 引入框架只会让依赖变重、启动变慢，判定本身并不需要它。
 */
public final class AnalysisServer {

    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final String STATIC_ROOT = "src/main/resources/static";

    private final AnalysisService service;
    private final TenantAuth auth;
    private final FeedbackStore store;
    private final ApprovalLedger ledger;
    private final PlatformBridgeHandler platformBridge;
    private final AuditLog auditLog;
    private final RateLimiter rateLimiter;
    private int port;
    private HttpsConfig httpsConfig;
    private HttpServer running;
    private java.util.concurrent.ExecutorService executor;

    /**
     * 启用 TLS。
     *
     * @param config 配置；null 表示不启用
     * @return 自身，便于链式调用
     */
    public AnalysisServer withHttps(HttpsConfig config) {
        this.httpsConfig = config;
        return this;
    }

    /**
     * 构造服务。
     *
     * @param service 分析服务
     * @param auth 多租户鉴权
     * @param port 端口
     * @param store 规则与错题的存储
     */
    public AnalysisServer(AnalysisService service, TenantAuth auth, int port, FeedbackStore store) {
        this(service, auth, port, store, new AuditLog(java.nio.file.Path.of("target/audit")),
                new RateLimiter(60));
    }

    /**
     * 构造服务，显式给出审计与限流。
     *
     * @param service 分析服务
     * @param auth 多租户鉴权
     * @param port 端口，0 表示随机可用端口
     * @param store 规则与错题的存储
     * @param auditLog 审计日志
     * @param rateLimiter 限流
     */
    public AnalysisServer(AnalysisService service, TenantAuth auth, int port, FeedbackStore store,
                          AuditLog auditLog, RateLimiter rateLimiter) {
        // 默认装配持久化账本：与错题/规则共用同一 FEEDBACK_DB，重启后审批结论不回退。
        this(service, auth, port, store, new ApprovalLedger(store), auditLog, rateLimiter);
    }

    /**
     * 构造服务，显式注入共享审批账本与数据访问策略。
     *
     * <p>为什么要能注入：跨平台审批与本地反馈必须共用同一账本与门禁策略，
     * 各自 new 一份会让「已批准」与「已放行」出现分叉。
     *
     * @param service 分析服务
     * @param auth 多租户鉴权
     * @param port 端口，0 表示随机可用端口
     * @param store 规则与错题的存储
     * @param ledger 共享审批账本
     * @param auditLog 审计日志
     * @param rateLimiter 限流
     */
    public AnalysisServer(AnalysisService service, TenantAuth auth, int port, FeedbackStore store,
                          ApprovalLedger ledger, AuditLog auditLog, RateLimiter rateLimiter) {
        this(service, auth, port, store, ledger, new AstDataAccessPolicy(), auditLog, rateLimiter);
    }

    /**
     * 构造服务，完整指定跨平台接入依赖。
     *
     * @param service 分析服务
     * @param auth 多租户鉴权
     * @param port 端口，0 表示随机可用端口
     * @param store 规则与错题的存储
     * @param ledger 共享审批账本
     * @param policy 共享数据访问策略
     * @param auditLog 审计日志
     * @param rateLimiter 限流
     */
    public AnalysisServer(AnalysisService service, TenantAuth auth, int port, FeedbackStore store,
                          ApprovalLedger ledger, DataAccessPolicy policy,
                          AuditLog auditLog, RateLimiter rateLimiter) {
        this.service = service;
        this.auth = auth;
        this.port = port;
        this.store = store;
        this.ledger = ledger;
        this.platformBridge = new PlatformBridgeHandler(service, auth, policy, ledger);
        this.auditLog = auditLog;
        this.rateLimiter = rateLimiter;
    }

    /** 实际监听的端口，便于测试用随机端口。 */
    public int port() {
        return port;
    }
    /**
     * 启动。
     *
     * @throws IOException 端口不可用
     */
    public void start() throws IOException {
        HttpServer server;
        if (httpsConfig != null) {
            // 生产必须走 TLS：令牌与数据都是明文，不能裸奔。
            com.sun.net.httpserver.HttpsServer httpsServer =
                    com.sun.net.httpserver.HttpsServer.create(new InetSocketAddress(port), 0);
            httpsServer.setHttpsConfigurator(
                    new com.sun.net.httpserver.HttpsConfigurator(httpsConfig.sslContext()));
            server = httpsServer;
        } else {
            server = HttpServer.create(new InetSocketAddress(port), 0);
        }
        server.createContext("/api/analyze", this::handleAnalyze);
        server.createContext("/api/ontology", this::handleOntology);
        // 规则审批：读取待审批列表，以及批准/拒绝单条。
        server.createContext("/api/patches", this::handlePatches);
        server.createContext("/api/platform/", this::handlePlatformBridge);
        server.createContext("/", this::handleStatic);
        // 线程池必须自己能关，否则 stop() 之后 JVM 仍然被非守护线程挂住。
        this.executor = Executors.newFixedThreadPool(8);
        server.setExecutor(executor);
        server.start();
        this.running = server;
        // 端口为 0 时由系统分配，必须回读实际端口。
        this.port = server.getAddress().getPort();
        System.out.println("data-agent 已启动：" + (httpsConfig != null ? "https" : "http")
                + "://localhost:" + port
                + (httpsConfig != null ? "" : "（未启用 TLS，仅限本地）"));
    }

    /**
     * 停止。
     *
     * <p>不提供停止就只能靠进程退出，测试里会泄漏端口与线程，
     * 灰度发布时也无法优雅下线。
     */
    public void stop() {
        if (running != null) {
            running.stop(0);
            running = null;
        }
        if (executor != null) {
            // 不关线程池，JVM 会一直等着这 8 个非守护线程。
            executor.shutdownNow();
            executor = null;
        }
    }

    /**
     * 命令行入口。
     *
     * @param args 忽略
     * @throws IOException 启动失败
     */
    public static void main(String[] args) throws IOException {
        Wiring.Runtime runtime = Wiring.create();
        AnalysisService service = new AnalysisService(runtime.registry(), runtime.executor(), runtime.reviewer());
        service.useGenerator(runtime.sqlGenerator());
        service.useIntentResolver(runtime.intentResolver());
        TenantAuth auth = new TenantAuth(
                System.getenv("API_TOKENS"), System.getenv().getOrDefault("API_TOKEN", "dev-token"));
        String feedbackPath = System.getenv().getOrDefault("FEEDBACK_DB", "target/eval/feedback");
        System.out.println("模型：" + runtime.modelLabel());
        System.out.println("租户：" + auth.tenants());
        new AnalysisServer(service, auth, 8080,
                new FeedbackStore(java.nio.file.Path.of(feedbackPath)))
                .withHttps(HttpsConfig.fromEnvironment())
                .start();
    }

    private void handleAnalyze(HttpExchange exchange) throws IOException {
        long startedAt = System.currentTimeMillis();
        String requestId = RequestId.fromOrCreate(exchange.getRequestHeaders().getFirst(RequestId.HEADER));
        exchange.getResponseHeaders().set(RequestId.HEADER, requestId);

        Optional<TenantAuth.Identity> identity =
                auth.authenticate(exchange.getRequestHeaders().getFirst("Authorization"));
        if (identity.isEmpty()) {
            // 未鉴权不消耗任何租户的额度。
            sendJson(exchange, 401, Map.of("error", "未授权", "requestId", requestId));
            auditLog.record(new AuditLog.Entry(requestId, null, null, null, false, null, false,
                    System.currentTimeMillis() - startedAt, 401, "未授权"));
            return;
        }
        String tenant = identity.get().tenant();

        Optional<Long> retryAfter = rateLimiter.acquire(tenant);
        if (retryAfter.isPresent()) {
            long seconds = Math.max(1L, retryAfter.get() / 1000);
            exchange.getResponseHeaders().set("Retry-After", String.valueOf(seconds));
            sendJson(exchange, 429, Map.of("error", "请求过于频繁", "requestId", requestId));
            auditLog.record(new AuditLog.Entry(requestId, tenant, null, null, false, null, false,
                    System.currentTimeMillis() - startedAt, 429, "限流"));
            return;
        }

        if (!"POST".equals(exchange.getRequestMethod())) {
            sendJson(exchange, 405, Map.of("error", "只接受 POST", "requestId", requestId));
            auditLog.record(new AuditLog.Entry(requestId, tenant, null, null, false, null, false,
                    System.currentTimeMillis() - startedAt, 405, "方法不允许"));
            return;
        }

        JsonNode body = MAPPER.readTree(exchange.getRequestBody().readAllBytes());
        List<String> filters = new ArrayList<>();
        if (body.has("filters") && body.get("filters").isArray()) {
            body.get("filters").forEach(node -> filters.add(node.asText()));
        }
        String metric = body.hasNonNull("metric") ? body.get("metric").asText() : null;
        String table = body.path("table").asText(com.example.dataagent.demo.DemoOntology.tableOf(metric));
        try {
            AnalysisResponse response = service.analyze(
                    body.path("question").asText(""),
                    metric,
                    table,
                    body.hasNonNull("dimension") ? body.get("dimension").asText() : null,
                    filters);
            // 先写审计再回响应：否则客户端可能在审计落盘前就拿到结果，
            // 一旦响应写出失败，这次请求就会在审计里消失。
            auditLog.record(new AuditLog.Entry(requestId, tenant, metric, response.sql(),
                    response.gatePassed(), response.verdict(), response.trusted(),
                    System.currentTimeMillis() - startedAt, 200, String.join("; ", response.gateReasons())));
            sendJson(exchange, 200, response);
        } catch (IllegalArgumentException e) {
            // 明确告诉调用方哪里不对，而不是抛 500 让它去猜。
            auditLog.record(new AuditLog.Entry(requestId, tenant, metric, null, false, null, false,
                    System.currentTimeMillis() - startedAt, 400, e.getMessage()));
            sendJson(exchange, 400, Map.of("error", String.valueOf(e.getMessage()), "requestId", requestId));
        }
    }

    private void handleOntology(HttpExchange exchange) throws IOException {
        sendJson(exchange, 200, service.registry().metricNames());
    }

    /**
     * 规则审批接口。
     *
     * <p>GET 返回全部规则；POST 带 {@code {"id":1,"action":"approve"|"reject"}}。
     * 只有未批准的规则能被拒绝，已批准的不能被悄悄删掉。
     */
    private void handlePatches(HttpExchange exchange) throws IOException {
        Optional<TenantAuth.Identity> identity =
                auth.authenticate(exchange.getRequestHeaders().getFirst("Authorization"));
        if (identity.isEmpty()) {
            sendJson(exchange, 401, Map.of("error", "未授权"));
            return;
        }
        // 只能看见和操作自己租户的规则。
        String tenant = identity.get().tenant();
        // 与 /api/platform/approvals 共用同一账本：两个入口的审批结论必须一致。
        if (ledger.records().stream()
                .anyMatch(record -> tenant.equals(record.idempotencyKey().tenant()))) {
            sendJson(exchange, 409, Map.of(
                    "error", "该租户已启用统一审批账本，请使用 /api/platform/approvals/decision"));
            return;
        }
        if ("GET".equals(exchange.getRequestMethod())) {
            sendJson(exchange, 200, store.loadAllPatches(tenant));
            return;
        }
        if (!"POST".equals(exchange.getRequestMethod())) {
            sendJson(exchange, 405, Map.of("error", "只接受 GET 或 POST"));
            return;
        }
        JsonNode body = MAPPER.readTree(exchange.getRequestBody().readAllBytes());
        long id = body.path("id").asLong();
        String action = body.path("action").asText("");
        boolean changed = switch (action) {
            case "approve" -> store.approvePatch(tenant, id);
            case "reject" -> store.rejectPatch(tenant, id);
            default -> false;
        };
        if (!changed) {
            sendJson(exchange, 400, Map.of("error", "无法处理该规则：" + id + " " + action));
            return;
        }
        sendJson(exchange, 200, Map.of("id", id, "action", action, "ok", true));
    }

    /**
     * 跨平台接入边界：统一转发给 {@link PlatformBridgeHandler}。
     *
     * <p>为什么是独立上下文：它与在线分析共享鉴权与策略，但不消耗在线限流额度，
     * 避免离线评估批量判定影响在线 SLA。
     */
    private void handlePlatformBridge(HttpExchange exchange) throws IOException {
        Optional<PlatformBridgeHandler.BridgeResponse> response = platformBridge.handle(
                exchange.getRequestURI().getPath(),
                exchange.getRequestMethod(),
                exchange.getRequestHeaders().getFirst("Authorization"),
                exchange.getRequestBody().readAllBytes());
        if (response.isEmpty()) {
            sendJson(exchange, 404, Map.of("error", "未知的平台端点"));
            return;
        }
        send(exchange, response.get().status(), response.get().contentType(), response.get().body());
    }

    private void handleStatic(HttpExchange exchange) throws IOException {
        String path = exchange.getRequestURI().getPath();
        if (path.equals("/")) {
            path = "/index.html";
        }
        Path root = Path.of(STATIC_ROOT).normalize();
        Path file = root.resolve(path.substring(1)).normalize();
        // 目录穿越必须挡在读取之前。
        if (!file.startsWith(root) || !Files.exists(file) || Files.isDirectory(file)) {
            send(exchange, 404, "text/plain; charset=utf-8", "not found".getBytes(StandardCharsets.UTF_8));
            return;
        }
        String contentType = path.endsWith(".css") ? "text/css; charset=utf-8"
                : path.endsWith(".js") ? "application/javascript; charset=utf-8"
                : "text/html; charset=utf-8";
        send(exchange, 200, contentType, Files.readAllBytes(file));
    }

    private void sendJson(HttpExchange exchange, int status, Object body) throws IOException {
        send(exchange, status, "application/json; charset=utf-8",
                MAPPER.writeValueAsBytes(body));
    }

    private void send(HttpExchange exchange, int status, String contentType, byte[] body)
            throws IOException {
        exchange.getResponseHeaders().set("Content-Type", contentType);
        exchange.sendResponseHeaders(status, body.length);
        try (OutputStream out = exchange.getResponseBody()) {
            out.write(body);
        }
    }
}
