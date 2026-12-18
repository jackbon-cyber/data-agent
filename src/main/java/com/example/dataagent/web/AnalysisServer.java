package com.example.dataagent.web;

import com.example.dataagent.demo.DemoData;
import com.example.dataagent.generate.QueryExecutor;
import com.example.dataagent.semantic.MetricDefinition;
import com.example.dataagent.semantic.SemanticRegistry;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.JsonNode;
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

/**
 * HTTP 入口：提供分析接口与静态前端。
 *
 * <p>为什么不用 Spring：本项目的重点是门禁与复核的判定逻辑，
 * 引入框架只会让依赖变重、启动变慢，判定本身并不需要它。
 */
public final class AnalysisServer {

    private static final int PORT = 8080;
    private static final String STATIC_ROOT = "src/main/resources/static";
    private static final ObjectMapper MAPPER = new ObjectMapper();

    private AnalysisServer() {
    }

    /**
     * 启动服务。
     *
     * @param args 忽略
     * @throws IOException 启动失败
     */
    public static void main(String[] args) throws IOException {
        SemanticRegistry registry = new SemanticRegistry();
        registry.registerObject("search_event", "搜索曝光与点击事件");
        registry.registerObject("line_output", "产线每日产出");
        registry.registerMetric(new MetricDefinition(
                "有效点击率", "sum(click_uv) / sum(exposure_uv)",
                List.of("is_test_account = 0"), List.of("category")));
        registry.registerMetric(new MetricDefinition(
                "不良率", "sum(defect_qty) / (sum(good_qty) + sum(defect_qty))",
                List.of(), List.of("line_id")));

        AnalysisService service = new AnalysisService(registry, new QueryExecutor(DemoData.create()));
        HttpServer server = HttpServer.create(new InetSocketAddress(PORT), 0);

        server.createContext("/api/analyze", exchange -> handleAnalyze(exchange, service));
        server.createContext("/api/ontology", exchange -> handleOntology(exchange, registry));
        server.createContext("/", exchange -> handleStatic(exchange));

        server.setExecutor(java.util.concurrent.Executors.newFixedThreadPool(4));
        server.start();
        System.out.println("data-agent 已启动：http://localhost:" + PORT);
    }

    private static void handleAnalyze(HttpExchange exchange, AnalysisService service) throws IOException {
        if (!"POST".equals(exchange.getRequestMethod())) {
            sendJson(exchange, 405, MAPPER.writeValueAsString(java.util.Map.of("error", "只接受 POST")));
            return;
        }
        JsonNode body = MAPPER.readTree(exchange.getRequestBody().readAllBytes());
        List<String> filters = new ArrayList<>();
        if (body.has("filters") && body.get("filters").isArray()) {
            body.get("filters").forEach(node -> filters.add(node.asText()));
        }
        String table = body.path("table").asText("search_event");
        if (body.path("metric").asText("").equals("不良率")) {
            table = "line_output";
        }
        AnalysisResponse response;
        try {
            response = service.analyze(
                    body.path("question").asText(""),
                    body.hasNonNull("metric") ? body.get("metric").asText() : null,
                    table,
                    body.hasNonNull("dimension") ? body.get("dimension").asText() : null,
                    filters);
        } catch (IllegalArgumentException e) {
            // 明确告诉调用方哪里不对，而不是抛 500 让它去猜。
            sendJson(exchange, 400,
                    MAPPER.writeValueAsString(java.util.Map.of("error", String.valueOf(e.getMessage()))));
            return;
        }
        sendJson(exchange, 200, MAPPER.writeValueAsString(response));
    }

    private static void handleOntology(HttpExchange exchange, SemanticRegistry registry) throws IOException {
        sendJson(exchange, 200, MAPPER.writeValueAsString(registry.metricNames()));
    }

    private static void handleStatic(HttpExchange exchange) throws IOException {
        String path = exchange.getRequestURI().getPath();
        if (path.equals("/")) {
            path = "/index.html";
        }
        Path file = Path.of(STATIC_ROOT, path).normalize();
        if (!file.startsWith(Path.of(STATIC_ROOT).normalize()) || !Files.exists(file)) {
            send(exchange, 404, "text/plain; charset=utf-8", "not found".getBytes(StandardCharsets.UTF_8));
            return;
        }
        String contentType = path.endsWith(".css") ? "text/css; charset=utf-8"
                : path.endsWith(".js") ? "application/javascript; charset=utf-8"
                : "text/html; charset=utf-8";
        send(exchange, 200, contentType, Files.readAllBytes(file));
    }

    private static void sendJson(HttpExchange exchange, int status, String body) throws IOException {
        send(exchange, status, "application/json; charset=utf-8", body.getBytes(StandardCharsets.UTF_8));
    }

    private static void send(HttpExchange exchange, int status, String contentType, byte[] body)
            throws IOException {
        exchange.getResponseHeaders().set("Content-Type", contentType);
        exchange.sendResponseHeaders(status, body.length);
        try (OutputStream out = exchange.getResponseBody()) {
            out.write(body);
        }
    }
}
