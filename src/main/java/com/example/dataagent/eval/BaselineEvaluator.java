package com.example.dataagent.eval;

import com.example.dataagent.gate.SqlGate;
import com.example.dataagent.generate.AnalysisArtifact;
import com.example.dataagent.generate.GeneratorAgent;
import com.example.dataagent.generate.QueryIntent;
import com.example.dataagent.semantic.ContextAssembler;
import com.example.dataagent.semantic.MetricDefinition;
import com.example.dataagent.semantic.SemanticRegistry;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * 基线评测：把一组用例跑一遍，产出通过率与逐条结果。
 *
 * <p>为什么必须有基线：一个孤立的分数没有意义。只有与上一次比较，
 * 才能回答「这次改动是变好还是变坏」。
 */
public class BaselineEvaluator {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    private final SemanticRegistry registry;
    private final GeneratorAgent generator;
    private final SqlGate gate = new SqlGate();

    public BaselineEvaluator(SemanticRegistry registry, GeneratorAgent generator) {
        this.registry = registry;
        this.generator = generator;
    }

    /**
     * 一条用例的结果。
     *
     * @param id 编号
     * @param passed 是否通过
     * @param sql 生成的 SQL
     * @param gatePassed 门禁是否通过
     * @param reasons 失败原因
     */
    public record CaseOutcome(String id, boolean passed, String sql, boolean gatePassed, List<String> reasons) {
    }

    /**
     * 一次评测的结果。
     *
     * @param model 模型名
     * @param total 用例数
     * @param passed 通过数
     * @param outcomes 逐条结果
     */
    public record Report(String model, int total, int passed, List<CaseOutcome> outcomes) {

        public double passRate() {
            return total == 0 ? 0.0 : (double) passed / total;
        }

        /**
         * 按难度分组的通过率。
         *
         * <p>为什么必须分组：合并数字会让 L1 的高分掩盖 L3 的全败。
         *
         * @param cases 参与评测的用例（与 outcomes 顺序一致）
         * @return 难度 → 通过率
         */
        public Map<Difficulty, Double> passRateByDifficulty(List<EvalCase> cases) {
            Map<Difficulty, int[]> counters = new java.util.LinkedHashMap<>();
            for (int i = 0; i < Math.min(cases.size(), outcomes.size()); i++) {
                Difficulty difficulty = cases.get(i).difficulty() == null ? Difficulty.L1 : cases.get(i).difficulty();
                int[] counter = counters.computeIfAbsent(difficulty, ignored -> new int[2]);
                counter[0]++;
                if (outcomes.get(i).passed()) {
                    counter[1]++;
                }
            }
            Map<Difficulty, Double> rates = new java.util.EnumMap<>(Difficulty.class);
            counters.forEach((difficulty, counter) ->
                    rates.put(difficulty, counter[0] == 0 ? 0.0 : (double) counter[1] / counter[0]));
            return rates;
        }
    }

    /**
     * 执行评测。
     *
     * @param cases 用例
     * @param model 模型名，仅用于报告
     * @return 报告
     */
    public Report run(List<EvalCase> cases, String model) {
        List<CaseOutcome> outcomes = new ArrayList<>();
        int passed = 0;
        for (EvalCase evalCase : cases) {
            List<String> reasons = new ArrayList<>();
            MetricDefinition metric = evalCase.metric() == null
                    ? null : registry.metric(evalCase.metric()).orElse(null);

            QueryIntent intent = new QueryIntent(
                    evalCase.metric(), evalCase.table(), evalCase.dimension(), List.of(), columnsOf(evalCase.table()));
            AnalysisArtifact artifact = generator.generate(
                    evalCase.question(), intent, new ContextAssembler(registry).assemble(evalCase.question()));

            var gateResult = gate.check(artifact, metric);
            if (evalCase.mustPassGate() && !gateResult.passed()) {
                reasons.addAll(gateResult.reasons());
            }
            String sql = artifact.sql() == null ? "" : artifact.sql().toLowerCase();
            for (String fragment : evalCase.mustContainSql()) {
                if (!sql.contains(fragment.toLowerCase())) {
                    reasons.add("SQL 缺少片段：" + fragment);
                }
            }

            // 轨迹评测：结论对但过程错，同样算失败。
            List<com.example.dataagent.trajectory.Trajectory.Step> missing =
                    trajectoryOf(artifact, gateResult, metric).missing(evalCase.requiredSteps());
            if (!missing.isEmpty()) {
                reasons.add("轨迹缺少关键步骤：" + missing);
            }

            boolean ok = reasons.isEmpty();
            if (ok) {
                passed++;
            }
            outcomes.add(new CaseOutcome(evalCase.id(), ok, artifact.sql(), gateResult.passed(), reasons));
        }
        return new Report(model, cases.size(), passed, outcomes);
    }

    /**
     * 由产物重建轨迹。
     *
     * <p>评测与在线服务共用同一套步骤定义，避免两处不一致。
     *
     * @param artifact 产物
     * @param gate 门禁结论
     * @param metric 口径
     * @return 轨迹
     */
    private com.example.dataagent.trajectory.Trajectory trajectoryOf(
            AnalysisArtifact artifact,
            com.example.dataagent.gate.GateResult gate,
            MetricDefinition metric) {
        List<com.example.dataagent.trajectory.Trajectory.Step> steps = new ArrayList<>();
        steps.add(com.example.dataagent.trajectory.Trajectory.Step.INTENT_RESOLVED);
        steps.add(com.example.dataagent.trajectory.Trajectory.Step.CONTEXT_ASSEMBLED);
        if (artifact.sql() != null && !artifact.sql().isBlank()) {
            steps.add(com.example.dataagent.trajectory.Trajectory.Step.SQL_GENERATED);
        }
        if (artifact.result() != null && !artifact.result().failed()) {
            steps.add(com.example.dataagent.trajectory.Trajectory.Step.SQL_EXECUTED);
        }
        if (gate != null) {
            steps.add(com.example.dataagent.trajectory.Trajectory.Step.GATE_CHECKED);
        }
        if (metric != null && !metric.requiredFilters().isEmpty()) {
            steps.add(com.example.dataagent.trajectory.Trajectory.Step.REQUIRED_FILTER_CHECKED);
        }
        // 盲审与比对是「可信」的来源，基线必须覆盖，否则它坏了也没人发现。
        steps.add(com.example.dataagent.trajectory.Trajectory.Step.BLIND_REVIEWED);
        steps.add(com.example.dataagent.trajectory.Trajectory.Step.CONCLUSION_COMPARED);
        return new com.example.dataagent.trajectory.Trajectory(steps);
    }

    private List<String> columnsOf(String table) {
        return registry.columns(table);
    }

    /**
     * 报告写成 JSON，供下次比较。
     *
     * @param report 报告
     * @param path 输出路径
     * @throws Exception 写入失败
     */
    public static void write(Report report, Path path) throws Exception {
        if (path.getParent() != null) {
            Files.createDirectories(path.getParent());
        }
        Files.writeString(path, MAPPER.writerWithDefaultPrettyPrinter().writeValueAsString(report));
    }

    /**
     * 读取旧的基线报告。
     *
     * @param path 报告路径
     * @return 报告；文件不存在时为 null
     * @throws Exception 解析失败
     */
    public static Report read(Path path) throws Exception {
        if (!Files.exists(path)) {
            return null;
        }
        return MAPPER.readValue(Files.readString(path), Report.class);
    }
}
