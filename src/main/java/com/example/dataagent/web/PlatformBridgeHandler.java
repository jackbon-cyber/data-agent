package com.example.dataagent.web;

import com.example.dataagent.contract.MetricContract;
import com.example.dataagent.eval.BaselineCases;
import com.example.dataagent.eval.adapter.DefaultRedactor;
import com.example.dataagent.feedback.approval.ApprovalLedger;
import com.example.dataagent.feedback.approval.PatchApprovalRecord;
import com.example.dataagent.feedback.approval.PatchIdempotencyKey;
import com.example.dataagent.policy.DataAccessPolicy;
import com.example.dataagent.policy.PolicyDecision;
import com.example.dataagent.semantic.MetricDefinition;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * 跨平台接入边界：把 P0/P1/P2 契约以 HTTP/JSON 协议暴露给 agent-platform 与 agentos-platform。
 *
 * <p>为什么单独成类：AnalysisServer 负责在线分析，跨平台边界负责协议转换与鉴权，
 * 两者职责不同；拆开后接入协议的变化不影响在线分析链路。
 *
 * <p>为什么端点形状直接复用平台既有适配器协议：
 * agent-platform 的 {@code HttpEvalJudgeAdapter} 与 {@code FileEvalDatasetAdapter}
 * 无需新增 Java 实现即可消费本边界；agentos-platform 通过可配置审批适配 Bean 消费
 * {@code /api/platform/approvals/*}。
 */
final class PlatformBridgeHandler {

    /** 判定指标名：与 PlatformEvalAdapter 一致。 */
    private static final String METRIC_CASE_PASS_RATE = "case_pass_rate";

    /** 数据集默认版本。 */
    private static final String DATASET_VERSION = "v1";

    /** 审批动作：批准。 */
    private static final String ACTION_APPROVE = "approve";

    /** 审批动作：拒绝。 */
    private static final String ACTION_REJECT = "reject";

    /** 审批动作：撤销。 */
    private static final String ACTION_REVOKE = "revoke";

    /** 拒绝时的默认理由。 */
    private static final String DEFAULT_REJECTION_REASON = "审批拒绝";

    private static final ObjectMapper MAPPER = new ObjectMapper();

    private final AnalysisService service;
    private final TenantAuth auth;
    private final DataAccessPolicy policy;
    private final ApprovalLedger ledger;

    PlatformBridgeHandler(
            AnalysisService service, TenantAuth auth, DataAccessPolicy policy, ApprovalLedger ledger) {
        this.service = service;
        this.auth = auth;
        this.policy = policy;
        this.ledger = ledger;
    }

    /** 处理平台边界请求，返回 {@code Optional.empty()} 表示路径不属于本边界。 */
    Optional<BridgeResponse> handle(String path, String method, String authHeader, byte[] bodyBytes)
            throws IOException {
        if (!path.startsWith("/api/platform/")) {
            return Optional.empty();
        }
        Optional<TenantAuth.Identity> identity = auth.authenticate(authHeader);
        // 判定期望与 agent-platform HttpEvalJudgeAdapter 一致：鉴权失败必须报错，而不是判 0 分。
        if (identity.isEmpty()) {
            return Optional.of(json(401, Map.of("error", "未授权")));
        }
        String tenant = identity.get().tenant();
        return Optional.of(switch (path) {
            case "/api/platform/judge" -> handleJudge(method, bodyBytes);
            case "/api/platform/eval-dataset" -> handleEvalDataset(method);
            case "/api/platform/policy-check" -> handlePolicyCheck(method, bodyBytes);
            case "/api/platform/semantic-contracts" -> handleSemanticContracts(method, tenant);
            case "/api/platform/approvals" -> handleApprovals(method, tenant, bodyBytes);
            case "/api/platform/approvals/decision" -> handleApprovalDecision(method, tenant, bodyBytes);
            default -> json(404, Map.of("error", "未知的平台端点: " + path));
        });
    }

    /**
     * 单条样本判定：协议对齐 agent-platform {@code HttpEvalJudgeAdapter}。
     *
     * <p>为什么按 expected 是否为空分流：开放题没有可比对的标准答案，
     * 此时由策略是否通过给出判定；有期望值时按归一化 SQL 文本比对，
     * 与平台规则判定器保持一致，不伪造语义相似度分数。
     */
    private BridgeResponse handleJudge(String method, byte[] bodyBytes) throws IOException {
        if (!"POST".equals(method)) {
            return json(405, Map.of("error", "只接受 POST"));
        }
        JsonNode body = read(bodyBytes);
        String actual = body.path("actual").asText("");
        String expected = body.path("expected").asText("");
        String sql = body.path("sql").asText(actual);
        PolicyDecision decision = policy.check(sql, List.of());
        String reason;
        double score;
        boolean passed;
        if (expected.isEmpty()) {
            passed = decision.allowed();
            score = passed ? 1.0d : 0.0d;
            reason = passed ? "SQL 数据访问策略通过" : "SQL 数据访问策略拒绝：" + String.join("; ", decision.reasons());
        } else if (isSqlStatement(expected)) {
            // 完整 SQL 期望：先过策略门禁，再精确比对归一化文本。
            passed = decision.allowed() && normalize(expected).equals(normalize(sql));
            score = passed ? 1.0d : 0.0d;
            reason = !decision.allowed()
                    ? "SQL 数据访问策略拒绝：" + String.join("; ", decision.reasons())
                    : passed ? "实际产出与期望结果一致" : "实际产出与期望结果不一致";
        } else {
            // 片段期望：与 BaselineEvaluator.mustContainSql 语义一致，检查门禁与必需片段。
            boolean contains = normalize(sql).toLowerCase().contains(normalize(expected).toLowerCase());
            passed = decision.allowed() && contains;
            score = passed ? 1.0d : 0.0d;
            reason = !decision.allowed()
                    ? "SQL 数据访问策略拒绝：" + String.join("; ", decision.reasons())
                    : passed ? "SQL 通过门禁且包含必需片段"
                    : "SQL 缺少必需片段或口径要求：" + expected;
        }
        return json(200, Map.of(
                "metric", METRIC_CASE_PASS_RATE,
                "score", score,
                "reason", DefaultRedactor.redact(reason),
                "passed", passed));
    }

    /**
     * 导出基线用例为平台 JSONL 数据集格式（每行 {@code id/input/expected/tag}）。
     *
     * <p>为什么输出文件而不是实现 EvalDatasetPort：文件型数据集是 agent-platform
     * 已有的生产实现，导出后连端口实现都不用新增，真正做到配置接入。
     */
    private BridgeResponse handleEvalDataset(String method) throws IOException {
        if (!"GET".equals(method)) {
            return json(405, Map.of("error", "只接受 GET"));
        }
        StringBuilder lines = new StringBuilder();
        for (var evalCase : BaselineCases.all()) {
            Map<String, String> line = new LinkedHashMap<>();
            line.put("id", evalCase.id());
            line.put("input", DefaultRedactor.redact(evalCase.question()));
            line.put("expected", evalCase.mustContainSql().isEmpty()
                    ? "" : String.join(" ", evalCase.mustContainSql()));
            line.put("tag", evalCase.difficulty() == null ? "L1" : evalCase.difficulty().name());
            lines.append(MAPPER.writeValueAsString(line)).append('\n');
        }
        return new BridgeResponse(200, "text/plain; charset=utf-8",
                lines.toString().getBytes(StandardCharsets.UTF_8));
    }

    /** P1 AST 策略检查：供跨平台调用方复用同一套门禁口径。 */
    private BridgeResponse handlePolicyCheck(String method, byte[] bodyBytes) throws IOException {
        if (!"POST".equals(method)) {
            return json(405, Map.of("error", "只接受 POST"));
        }
        JsonNode body = read(bodyBytes);
        String sql = body.path("sql").asText("");
        List<String> requiredFilters = new ArrayList<>();
        body.path("requiredFilters").forEach(node -> requiredFilters.add(node.asText()));
        PolicyDecision decision = policy.check(sql, requiredFilters);
        return json(200, Map.of(
                "allowed", decision.allowed(),
                "violations", decision.violations().stream().map(Enum::name).toList(),
                "reasons", DefaultRedactor.redact(String.join("; ", decision.reasons()))));
    }

    /** P0 语义契约查询：口径定义的唯一权威来源。 */
    private BridgeResponse handleSemanticContracts(String method, String tenant) throws IOException {
        if (!"GET".equals(method)) {
            return json(405, Map.of("error", "只接受 GET"));
        }
        List<Map<String, Object>> contracts = new ArrayList<>();
        Set<String> metricNames = service.registry().metricNames(tenant);
        // 演示底座只在 default 租户装载语义定义；跨租户请求回退到默认口径视图，
        // 而不是返回空集让调用方误以为"这个租户没有指标"。
        String contractTenant = metricNames.isEmpty()
                ? com.example.dataagent.semantic.SemanticRegistry.DEFAULT_TENANT : tenant;
        if (metricNames.isEmpty()) {
            metricNames = service.registry().metricNames(contractTenant);
        }
        for (String name : metricNames) {
            Optional<MetricDefinition> definition = service.registry().metric(contractTenant, name);
            if (definition.isEmpty()) {
                continue;
            }
            Optional<MetricContract> contract =
                    service.registry().contracts().metric(contractTenant, name);
            Map<String, Object> entry = new LinkedHashMap<>();
            entry.put("name", name);
            entry.put("expression", definition.get().expression());
            entry.put("requiredFilters", definition.get().requiredFilters());
            entry.put("dimensions", definition.get().dimensions());
            contract.ifPresent(value -> entry.put("version", value.version()));
            contracts.add(entry);
        }
        return json(200, Map.of("tenant", tenant, "metrics", contracts));
    }

    /** 查询或提交补丁审批账本（P2 ApprovalLedger 的 HTTP 镜像）。 */
    private BridgeResponse handleApprovals(String method, String tenant, byte[] bodyBytes)
            throws IOException {
        if ("GET".equals(method)) {
            List<Map<String, Object>> records = new ArrayList<>();
            for (PatchApprovalRecord record : ledger.records()) {
                if (!tenant.equals(record.idempotencyKey().tenant())) {
                    continue;
                }
                Map<String, Object> entry = new LinkedHashMap<>();
                entry.put("key", record.idempotencyKey().asText());
                entry.put("status", record.status().name());
                entry.put("description", record.description());
                entry.put("reviewer", record.reviewer());
                entry.put("reason", record.reason());
                entry.put("history", record.history());
                records.add(entry);
            }
            return json(200, Map.of("tenant", tenant, "records", records));
        }
        if ("POST".equals(method)) {
            JsonNode body = read(bodyBytes);
            String outcomeId = body.path("outcomeId").asText("");
            String category = body.path("category").asText("");
            String description = body.path("description").asText("");
            if (outcomeId.isBlank() || category.isBlank()) {
                return json(400, Map.of("error", "outcomeId 与 category 均不能为空"));
            }
            PatchApprovalRecord record = ledger.submit(tenant, outcomeId, category, description);
            return json(200, Map.of(
                    "key", record.idempotencyKey().asText(),
                    "status", record.status().name(),
                    "idempotent", true));
        }
        return json(405, Map.of("error", "只接受 GET 或 POST"));
    }

    /** 审批决定：批准/拒绝/撤销；未经批准的补丁绝不进入生效集合。 */
    private BridgeResponse handleApprovalDecision(String method, String tenant, byte[] bodyBytes)
            throws IOException {
        if (!"POST".equals(method)) {
            return json(405, Map.of("error", "只接受 POST"));
        }
        JsonNode body = read(bodyBytes);
        String outcomeId = body.path("outcomeId").asText("");
        String category = body.path("category").asText("");
        String reviewer = body.path("reviewer").asText("");
        String reason = body.path("reason").asText("");
        if (outcomeId.isBlank() || category.isBlank()) {
            return json(400, Map.of("error", "outcomeId 与 category 均不能为空"));
        }
        PatchIdempotencyKey key = new PatchIdempotencyKey(tenant, outcomeId, category);
        try {
            PatchApprovalRecord record = switch (body.path("action").asText("")) {
                case ACTION_APPROVE -> ledger.approve(key, reviewer);
                case ACTION_REJECT -> ledger.reject(key, reason.isBlank() ? DEFAULT_REJECTION_REASON : reason);
                case ACTION_REVOKE -> ledger.revoke(key, reason);
                default -> null;
            };
            if (record == null) {
                return json(400, Map.of("error", "不支持的审批动作"));
            }
            return json(200, Map.of(
                    "key", record.idempotencyKey().asText(),
                    "status", record.status().name(),
                    "effective", record.effective()));
        } catch (IllegalArgumentException | IllegalStateException exception) {
            return json(409, Map.of("error", exception.getMessage()));
        }
    }

    /** 归一化 SQL 文本，仅去掉首尾空白与末尾分号，避免格式差异导致误判。 */
    private static String normalize(String sql) {
        String trimmed = sql.trim();
        return trimmed.endsWith(";") ? trimmed.substring(0, trimmed.length() - 1).trim() : trimmed;
    }

    /** 判断期望值是否为完整 SQL 语句；片段期望按包含语义判定。 */
    private static boolean isSqlStatement(String expected) {
        String lower = expected.trim().toLowerCase();
        return lower.startsWith("select ") || lower.startsWith("with ");
    }

    private static JsonNode read(byte[] bodyBytes) throws IOException {
        return bodyBytes.length == 0 ? MAPPER.createObjectNode() : MAPPER.readTree(bodyBytes);
    }

    private static BridgeResponse json(int status, Object body) throws IOException {
        return new BridgeResponse(status, "application/json; charset=utf-8",
                MAPPER.writeValueAsBytes(body));
    }

    /** 简化的 HTTP 响应载体。 */
    record BridgeResponse(int status, String contentType, byte[] body) {
    }
}
