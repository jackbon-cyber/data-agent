package com.example.dataagent.web;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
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
    private final ApiAuth auth;
    private final int port;
    private final FeedbackStore store;

    /**
     * 构造服务。
     *
     * @param service 分析服务
     * @param auth 鉴权
     * @param port 端口
     * @param store 规则与错题的存储
     */
    public AnalysisServer(AnalysisService service, ApiAuth auth, int port, FeedbackStore store) {
        this.service = service;
        this.auth = auth;
        this.port = port;
        this.store = store;
    }
    /**
     * 启动。
     *
     * @throws IOException 端口不可用
     */
    public void start() throws IOException {
        HttpServer server = HttpServer.create(new InetSocketAddress(port), 0);
        server.createContext("/api/analyze", this::handleAnalyze);
        server.createContext("/api/ontology", this::handleOntology);
        // 规则审批：读取待审批列表，以及批准/拒绝单条。
        server.createContext("/api/patches", this::handlePatches);
        server.createContext("/", this::handleStatic);
        server.setExecutor(Executors.newFixedThreadPool(8));
        server.start();
        System.out.println("data-agent 已启动：http://localhost:" + port);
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
        String token = System.getenv().getOrDefault("API_TOKEN", "dev-token");
        String feedbackPath = System.getenv().getOrDefault("FEEDBACK_DB", "target/eval/feedback");
        System.out.println("模型：" + runtime.modelLabel());
        new AnalysisServer(service, new ApiAuth(token), 8080,
                new FeedbackStore(java.nio.file.Path.of(feedbackPath))).start();
    }

    private void handleAnalyze(HttpExchange exchange) throws IOException {
        if (!auth.isAuthorized(exchange.getRequestHeaders().getFirst("Authorization"))) {
            sendJson(exchange, 401, Map.of("error", "未授权"));
            return;
        }
        if (!"POST".equals(exchange.getRequestMethod())) {
            sendJson(exchange, 405, Map.of("error", "只接受 POST"));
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
            sendJson(exchange, 200, response);
        } catch (IllegalArgumentException e) {
            // 明确告诉调用方哪里不对，而不是抛 500 让它去猜。
            sendJson(exchange, 400, Map.of("error", String.valueOf(e.getMessage())));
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
        if (!auth.isAuthorized(exchange.getRequestHeaders().getFirst("Authorization"))) {
            sendJson(exchange, 401, Map.of("error", "未授权"));
            return;
        }
        if ("GET".equals(exchange.getRequestMethod())) {
            sendJson(exchange, 200, store.loadAllPatches());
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
            case "approve" -> store.approvePatch(id);
            case "reject" -> store.rejectPatch(id);
            default -> false;
        };
        if (!changed) {
            sendJson(exchange, 400, Map.of("error", "无法处理该规则：" + id + " " + action));
            return;
        }
        sendJson(exchange, 200, Map.of("id", id, "action", action, "ok", true));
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
