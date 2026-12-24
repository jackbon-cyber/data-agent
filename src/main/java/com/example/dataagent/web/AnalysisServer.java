package com.example.dataagent.web;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.example.dataagent.feedback.approval.ApprovalLedger;
import com.example.dataagent.policy.AstDataAccessPolicy;
import com.example.dataagent.policy.DataAccessPolicy;
import com.example.dataagent.store.FeedbackStore;
import com.example.dataagent.web.ratelimit.InMemoryRateLimitStore;
import com.example.dataagent.web.ratelimit.RateLimitStore;
import com.example.dataagent.web.ratelimit.RedisRateLimitStore;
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
    private Metrics metrics;
    private double tracingSampleRate;
    private final int maxRequestBytes;
    private final int shutdownGraceSeconds;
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
     * 默认装配：审计目录 target/audit、限流 60/分钟、持久化账本与默认策略。
     *
     * <p>为什么单独提供：测试与本地运行不需要逐个拼装依赖，但绝不能绕过
     * RuntimeConfiguration 的生产装配（见 main）——共享 Redis 等由工厂方法的另一重载承接。
     *
     * @param service 分析服务
     * @param auth 多租户鉴权
     * @param port 端口，0 表示随机可用端口
     * @param store 规则与错题的存储
     * @return 已装配的服务（未启动）
     */
    public static AnalysisServer createDefault(AnalysisService service, TenantAuth auth,
                                               int port, FeedbackStore store) {
        return create(service, auth, port, store,
                new AuditLog(java.nio.file.Path.of("target/audit")), new RateLimiter(60));
    }

    /**
     * 显式给出审计与限流，其余取默认装配（持久化账本、默认策略、默认运行参数）。
     *
     * @param service 分析服务
     * @param auth 多租户鉴权
     * @param port 端口，0 表示随机可用端口
     * @param store 规则与错题的存储
     * @param auditLog 审计日志
     * @param rateLimiter 限流
     * @return 已装配的服务（未启动）
     */
    public static AnalysisServer create(AnalysisService service, TenantAuth auth,
                                        int port, FeedbackStore store,
                                        AuditLog auditLog, RateLimiter rateLimiter) {
        return createWithRuntimeLimits(service, auth, port, store, auditLog, rateLimiter,
                RuntimeConfiguration.DEFAULT_MAX_REQUEST_BYTES,
                RuntimeConfiguration.DEFAULT_SHUTDOWN_GRACE_SECONDS);
    }

    /**
     * 显式注入共享审批账本（跨平台审批与本地反馈必须共用同一实例，否则结论分叉），
     * 策略与运行参数取默认值。
     *
     * @param service 分析服务
     * @param auth 多租户鉴权
     * @param port 端口，0 表示随机可用端口
     * @param store 规则与错题的存储
     * @param ledger 共享审批账本
     * @param auditLog 审计日志
     * @param rateLimiter 限流
     * @return 已装配的服务（未启动）
     */
    public static AnalysisServer createWithSharedLedger(AnalysisService service, TenantAuth auth,
                                                        int port, FeedbackStore store,
                                                        ApprovalLedger ledger,
                                                        AuditLog auditLog, RateLimiter rateLimiter) {
        return new AnalysisServer(service, auth, port, store, ledger, new AstDataAccessPolicy(),
                auditLog, rateLimiter,
                RuntimeConfiguration.DEFAULT_MAX_REQUEST_BYTES,
                RuntimeConfiguration.DEFAULT_SHUTDOWN_GRACE_SECONDS);
    }

    /**
     * 显式给出运行时限制，账本与策略取默认装配。
     *
     * <p>唯一创建默认持久化账本的地方：与错题/规则共用同一 FEEDBACK_DB，
     * 重启后审批结论不回退。生产入口 main 只走此工厂，不再直接 new。
     *
     * @param service 分析服务
     * @param auth 多租户鉴权
     * @param port 端口，0 表示随机可用端口
     * @param store 规则与错题的存储
     * @param auditLog 审计日志
     * @param rateLimiter 限流
     * @param maxRequestBytes 请求体最大字节数
     * @param shutdownGraceSeconds 停机宽限秒数
     * @return 已装配的服务（未启动）
     */
    public static AnalysisServer createWithRuntimeLimits(AnalysisService service, TenantAuth auth,
                                                         int port, FeedbackStore store,
                                                         AuditLog auditLog, RateLimiter rateLimiter,
                                                         int maxRequestBytes, int shutdownGraceSeconds) {
        return new AnalysisServer(service, auth, port, store, new ApprovalLedger(store),
                new AstDataAccessPolicy(), auditLog, rateLimiter,
                maxRequestBytes, shutdownGraceSeconds);
    }

    /**
     * 唯一主构造器：字段全部在此定值，其余入口一律经工厂方法委托到这里，
     * 避免多构造器排列组合导致的误匹配与 Javadoc/签名漂移。
     * 平台桥与本地补丁接口共用同一 ledger 与 policy 实例，这是审批结论一致的前提。
     */
    private AnalysisServer(AnalysisService service, TenantAuth auth, int port, FeedbackStore store,
                           ApprovalLedger ledger, DataAccessPolicy policy,
                           AuditLog auditLog, RateLimiter rateLimiter,
                           int maxRequestBytes, int shutdownGraceSeconds) {
        this.service = service;
        this.auth = auth;
        this.port = port;
        this.store = store;
        this.ledger = ledger;
        this.platformBridge = new PlatformBridgeHandler(service, auth, policy, ledger);
        this.auditLog = auditLog;
        this.rateLimiter = rateLimiter;
        this.metrics = new Metrics();
        this.tracingSampleRate = 1.0;
        this.maxRequestBytes = maxRequestBytes;
        this.shutdownGraceSeconds = shutdownGraceSeconds;
    }

    /** 共享审批账本（包内可见，供测试断言桥与本地接口共用同一实例）。 */
    ApprovalLedger ledger() {
        return ledger;
    }

    /**
     * 注入指标与采样率。
     *
     * <p>为什么用链式设置而不是再加一个构造器：可观测组件在装配完成后才齐全
     * （限流器需与指标共享实例），用链式注入避免把采样率塞进工厂签名。
     *
     * @param metrics 指标；与限流器共享同一个实例才能看到存储故障
     * @param tracingSampleRate 追踪采样率 0..1
     * @return 自身
     */
    public AnalysisServer withObservability(Metrics metrics, double tracingSampleRate) {
        if (tracingSampleRate < 0.0 || tracingSampleRate > 1.0) {
            throw new IllegalArgumentException("采样率必须在 0 与 1 之间，实际：" + tracingSampleRate);
        }
        this.metrics = metrics;
        this.tracingSampleRate = tracingSampleRate;
        return this;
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
        // 探针与指标：不需要鉴权，也绝不返回业务数据。
        server.createContext("/healthz", exchange -> sendJson(exchange, 200,
                Map.of("status", "alive")));
        server.createContext("/ready", this::handleReady);
        server.createContext("/metrics", exchange -> send(exchange, 200,
                "text/plain; version=0.0.4; charset=utf-8",
                metrics.render().getBytes(StandardCharsets.UTF_8)));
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
     * 优雅停机：先停止接收，再等待在途请求，最后强制关闭线程池。
     *
     * <p>为什么不能直接 {@code stop(0)} + {@code shutdownNow}：
     * 正在跑的分析会被拦腰截断，调用方拿到的是连接重置而不是结果，
     * 而这次分析的成本（查询、模型调用）已经付过了。
     */
    public void stop() {
        if (running != null) {
            // 参数是「等待多少秒后关闭监听」：给了宽限期，在途请求才能写完响应。
            running.stop(shutdownGraceSeconds);
            running = null;
        }
        if (executor != null) {
            executor.shutdown();
            try {
                if (!executor.awaitTermination(shutdownGraceSeconds, java.util.concurrent.TimeUnit.SECONDS)) {
                    // 宽限期已过仍有任务：只能强制中断，避免进程无法退出。
                    executor.shutdownNow();
                }
            } catch (InterruptedException e) {
                executor.shutdownNow();
                Thread.currentThread().interrupt();
            }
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
        // 配置先于一切组件：非法配置必须在开端口之前失败。
        RuntimeConfiguration configuration = RuntimeConfiguration.fromEnvironment();
        Wiring.Runtime runtime = Wiring.create(configuration);
        AnalysisService service = new AnalysisService(runtime.registry(), runtime.executor(), runtime.reviewer());
        service.useGenerator(runtime.sqlGenerator());
        service.useIntentResolver(runtime.intentResolver());
        TenantAuth auth = new TenantAuth(
                System.getenv("API_TOKENS"), System.getenv().getOrDefault("API_TOKEN", "dev-token"));
        String feedbackPath = System.getenv().getOrDefault("FEEDBACK_DB", "target/eval/feedback");
        Metrics metrics = new Metrics();
        RateLimitStore rateLimitStore = configuration.sharedRateLimit()
                ? new RedisRateLimitStore(java.net.URI.create(configuration.redisUrl()),
                        configuration.redisTimeoutMillis())
                : new InMemoryRateLimitStore();
        AuditLog auditLog = new AuditLog(configuration.auditLogDirectory(), configuration.auditLogRetentionDays());
        // 启动即清理一次：常驻实例可能长时间没有跨天写入。
        auditLog.prune();
        System.out.println("模型：" + runtime.modelLabel());
        System.out.println("租户：" + auth.tenants());
        System.out.println("限流：" + configuration.rateLimitPerMinute() + " 次/分钟/租户，后端 "
                + configuration.rateLimitBackend() + "，审计目录：" + configuration.auditLogDirectory()
                + "（留存 " + configuration.auditLogRetentionDays() + " 天）");
        AnalysisServer server = AnalysisServer.createWithRuntimeLimits(service, auth, 8080,
                new FeedbackStore(java.nio.file.Path.of(feedbackPath)),
                auditLog,
                new RateLimiter(configuration.rateLimitPerMinute(), rateLimitStore, metrics),
                configuration.maxRequestBytes(),
                configuration.shutdownGraceSeconds())
                .withObservability(metrics, configuration.tracingSampleRate())
                .withHttps(HttpsConfig.fromEnvironment());
        server.start();
        // 注册停机钩子：收到 SIGTERM 时先停止接收，再等在途请求结束。
        Runtime.getRuntime().addShutdownHook(new Thread(server::stop, "data-agent-shutdown"));
    }

    private void handleAnalyze(HttpExchange exchange) throws IOException {
        long startedAt = System.currentTimeMillis();
        String requestId = RequestId.fromOrCreate(exchange.getRequestHeaders().getFirst(RequestId.HEADER));
        exchange.getResponseHeaders().set(RequestId.HEADER, requestId);
        // 追踪上下文：非法请求头被忽略并重新生成，绝不因此拒绝请求。
        TraceContext trace = TraceContext.fromHeaderOrNew(
                exchange.getRequestHeaders().getFirst(TraceContext.HEADER), tracingSampleRate);
        exchange.getResponseHeaders().set(TraceContext.HEADER, trace.header());

        Optional<TenantAuth.Identity> identity =
                auth.authenticate(exchange.getRequestHeaders().getFirst("Authorization"));
        if (identity.isEmpty()) {
            // 未鉴权不消耗任何租户的额度。
            sendJson(exchange, 401, Map.of("error", "未授权", "requestId", requestId));
            auditLog.record(new AuditLog.Entry(requestId, null, null, null, false, null, false,
                    System.currentTimeMillis() - startedAt, 401, "未授权"), trace);
            metrics.requestFinished(401, System.currentTimeMillis() - startedAt);
            return;
        }
        String tenant = identity.get().tenant();

        Optional<Long> retryAfter = rateLimiter.acquire(tenant);
        if (retryAfter.isPresent()) {
            long seconds = Math.max(1L, retryAfter.get() / 1000);
            exchange.getResponseHeaders().set("Retry-After", String.valueOf(seconds));
            sendJson(exchange, 429, Map.of("error", "请求过于频繁", "requestId", requestId));
            auditLog.record(new AuditLog.Entry(requestId, tenant, null, null, false, null, false,
                    System.currentTimeMillis() - startedAt, 429, "限流"), trace);
            metrics.rateLimited();
            metrics.requestFinished(429, System.currentTimeMillis() - startedAt);
            return;
        }

        if (!"POST".equals(exchange.getRequestMethod())) {
            sendJson(exchange, 405, Map.of("error", "只接受 POST", "requestId", requestId));
            auditLog.record(new AuditLog.Entry(requestId, tenant, null, null, false, null, false,
                    System.currentTimeMillis() - startedAt, 405, "方法不允许"), trace);
            metrics.requestFinished(405, System.currentTimeMillis() - startedAt);
            return;
        }

        // 先看声明长度，再看实际字节：声明可以撒谎，实际读取才是真的。
        long declaredLength = parseContentLength(exchange.getRequestHeaders().getFirst("Content-Length"));
        if (declaredLength > maxRequestBytes) {
            sendTooLarge(exchange, requestId, tenant, startedAt, declaredLength);
            return;
        }
        byte[] rawBody;
        try (java.io.InputStream in = exchange.getRequestBody()) {
            rawBody = readAtMost(in, maxRequestBytes);
        }
        if (rawBody == null) {
            sendTooLarge(exchange, requestId, tenant, startedAt, -1L);
            return;
        }

        JsonNode body;
        try {
            body = MAPPER.readTree(rawBody);
        } catch (IOException malformed) {
            auditLog.record(new AuditLog.Entry(requestId, tenant, null, null, false, null, false,
                    System.currentTimeMillis() - startedAt, 400, "请求体不是合法 JSON"), trace);
            sendJson(exchange, 400, Map.of("error", "请求体不是合法 JSON", "requestId", requestId));
            metrics.requestFinished(400, System.currentTimeMillis() - startedAt);
            return;
        }
        List<String> filters = new ArrayList<>();
        if (body.has("filters") && body.get("filters").isArray()) {
            body.get("filters").forEach(node -> filters.add(node.asText()));
        }
        String metric = body.hasNonNull("metric") ? body.get("metric").asText() : null;
        String table = body.path("table").asText(com.example.dataagent.demo.DemoOntology.tableOf(metric));
        try {
            AnalysisResponse response = service.analyze(
                    tenant,
                    body.path("question").asText(""),
                    metric,
                    table,
                    body.hasNonNull("dimension") ? body.get("dimension").asText() : null,
                    filters,
                    trace);
            // 先写审计再回响应：否则客户端可能在审计落盘前就拿到结果，
            // 一旦响应写出失败，这次请求就会在审计里消失。
            auditLog.record(new AuditLog.Entry(requestId, tenant, metric, response.sql(),
                    response.gatePassed(), response.verdict(), response.trusted(),
                    System.currentTimeMillis() - startedAt, 200, String.join("; ", response.gateReasons())), trace);
            recordOutcomeMetrics(response, System.currentTimeMillis() - startedAt);
            sendJson(exchange, 200, response);
        } catch (IllegalArgumentException e) {
            // 明确告诉调用方哪里不对，而不是抛 500 让它去猜。
            auditLog.record(new AuditLog.Entry(requestId, tenant, metric, null, false, null, false,
                    System.currentTimeMillis() - startedAt, 400, e.getMessage()), trace);
            sendJson(exchange, 400, Map.of("error", String.valueOf(e.getMessage()), "requestId", requestId));
            metrics.requestFinished(400, System.currentTimeMillis() - startedAt);
        } catch (RuntimeException unexpected) {
            // 兜底：任何未预期异常都必须留下审计与请求 ID。
            // 为什么不返回堆栈：堆栈会泄露内部路径与类名给调用方，只留在服务端日志。
            System.err.println("请求 " + requestId + " 失败：" + unexpected);
            unexpected.printStackTrace();
            auditLog.record(new AuditLog.Entry(requestId, tenant, metric, null, false, null, false,
                    System.currentTimeMillis() - startedAt, 500,
                    unexpected.getClass().getSimpleName() + ": " + unexpected.getMessage()), trace);
            sendJson(exchange, 500, Map.of("error", "服务内部错误", "requestId", requestId));
            metrics.requestFinished(500, System.currentTimeMillis() - startedAt);
        }
    }

    /** 把一次分析的结论计入指标。 */
    private void recordOutcomeMetrics(AnalysisResponse response, long elapsedMillis) {
        metrics.requestFinished(200, elapsedMillis);
        if (!response.gatePassed()) {
            for (String issue : response.gateIssues()) {
                try {
                    metrics.gateBlocked(com.example.dataagent.gate.GateIssue.valueOf(issue));
                } catch (IllegalArgumentException unknownIssue) {
                    // 未知类别不进入指标：标签值必须来自枚举，否则就是基数陷阱。
                }
            }
        }
        try {
            metrics.reviewVerdict(com.example.dataagent.verify.Verdict.valueOf(response.verdict()));
        } catch (IllegalArgumentException | NullPointerException unknownVerdict) {
            // 同上：只统计已知的三级判定。
        }
    }

    /**
     * 就绪探针：依赖不可用时返回 503 并逐项说明。
     *
     * <p>为什么与存活探针分开：本体文件损坏不该让容器被判定为「进程已死」而反复重启，
     * 那只会让故障更难观察。
     */
    private void handleReady(HttpExchange exchange) throws IOException {
        boolean databaseUp = service.databaseReady();
        boolean ontologyUp = !service.registry().objectNames().isEmpty();
        boolean ready = databaseUp && ontologyUp;
        Map<String, Object> body = new java.util.LinkedHashMap<>();
        body.put("ready", ready);
        body.put("checks", Map.of("database", databaseUp ? "up" : "down",
                "ontology", ontologyUp ? "up" : "down"));
        sendJson(exchange, ready ? 200 : 503, body);
    }

    /** 解析 Content-Length；缺失或非法时返回 -1。 */
    private long parseContentLength(String raw) {
        if (raw == null || raw.isBlank()) {
            return -1L;
        }
        try {
            return Long.parseLong(raw.trim());
        } catch (NumberFormatException e) {
            return -1L;
        }
    }

    /**
     * 最多读取 {@code limit} 字节。
     *
     * <p>为什么多读一个字节：正好读满 limit 时无法区分「刚好」与「还有更多」，
     * 多读一个字节才能确定是否超限。
     *
     * @param in 输入流
     * @param limit 上限
     * @return 内容；超限时为 null
     */
    private byte[] readAtMost(java.io.InputStream in, int limit) throws IOException {
        java.io.ByteArrayOutputStream buffer = new java.io.ByteArrayOutputStream();
        byte[] chunk = new byte[8192];
        int read;
        while ((read = in.read(chunk)) != -1) {
            if (buffer.size() + read > limit) {
                return null;
            }
            buffer.write(chunk, 0, read);
        }
        return buffer.toByteArray();
    }

    private void sendTooLarge(HttpExchange exchange, String requestId, String tenant,
                              long startedAt, long declaredLength) throws IOException {
        String reason = declaredLength >= 0
                ? "请求体过大：" + declaredLength + " 字节，上限 " + maxRequestBytes
                : "请求体过大，上限 " + maxRequestBytes;
        auditLog.record(new AuditLog.Entry(requestId, tenant, null, null, false, null, false,
                System.currentTimeMillis() - startedAt, 413, reason));
        sendJson(exchange, 413, Map.of("error", "请求体过大", "limit", maxRequestBytes, "requestId", requestId));
        metrics.requestFinished(413, System.currentTimeMillis() - startedAt);
    }

    private void handleOntology(HttpExchange exchange) throws IOException {
        Optional<TenantAuth.Identity> identity =
                auth.authenticate(exchange.getRequestHeaders().getFirst("Authorization"));
        if (identity.isEmpty()) {
            sendJson(exchange, 401, Map.of("error", "未授权"));
            return;
        }
        // 元数据也要按租户返回：全局返回等于泄露其他租户的口径名。
        sendJson(exchange, 200, service.registry().metricNames(identity.get().tenant()));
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
