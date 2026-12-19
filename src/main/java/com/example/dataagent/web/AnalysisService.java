package com.example.dataagent.web;

import com.example.dataagent.gate.GateResult;
import com.example.dataagent.gate.SqlGate;
import com.example.dataagent.generate.AnalysisArtifact;
import com.example.dataagent.generate.GeneratorAgent;
import com.example.dataagent.generate.QueryExecutor;
import com.example.dataagent.generate.QueryIntent;
import com.example.dataagent.generate.QueryResult;
import com.example.dataagent.generate.SqlGenerator;
import com.example.dataagent.generate.TemplateSqlGenerator;
import com.example.dataagent.intent.ExplicitIntentResolver;
import com.example.dataagent.intent.IntentResolver;
import com.example.dataagent.intent.IntentSource;
import com.example.dataagent.intent.ResolvedIntent;
import com.example.dataagent.semantic.ContextAssembler;
import com.example.dataagent.semantic.MetricDefinition;
import com.example.dataagent.semantic.SemanticRegistry;
import com.example.dataagent.trajectory.Trajectory;
import com.example.dataagent.trajectory.TrajectoryRecorder;
import com.example.dataagent.verify.BlindReviewInput;
import com.example.dataagent.verify.BlindReviewer;
import com.example.dataagent.verify.ConclusionComparator;
import com.example.dataagent.verify.IndependentReviewer;
import com.example.dataagent.verify.ReviewOpinion;
import com.example.dataagent.verify.AssertionType;
import com.example.dataagent.verify.StructuredConclusion;
import com.example.dataagent.verify.Verdict;
import java.util.List;
import java.util.Optional;

/**
 * 一次完整分析的编排：生成 → 门禁 → 盲审 → 比较 → 响应。
 *
 * <p>为什么门禁失败时仍然跑复核：使用者需要同时看到「代码怎么判」与
 * 「独立复核怎么判」，两者一致才说明判定可信。
 */
public class AnalysisService {

    private final SemanticRegistry registry;
    private final QueryExecutor executor;
    private final SqlGate gate = new SqlGate();
    private final BlindReviewer reviewer;
    private final ConclusionComparator comparator = new ConclusionComparator();
    private SqlGenerator sqlGenerator = new TemplateSqlGenerator();
    private IntentResolver intentResolver = new ExplicitIntentResolver();

    public AnalysisService(SemanticRegistry registry, QueryExecutor executor, BlindReviewer reviewer) {
        this.registry = registry;
        this.executor = executor;
        this.reviewer = reviewer;
    }

    /** 使用确定性复核者的简写。 */
    public AnalysisService(SemanticRegistry registry, QueryExecutor executor) {
        this(registry, executor, new IndependentReviewer(executor));
    }

    /**
     * 设置 SQL 生成器。
     *
     * @param sqlGenerator 生成器
     */
    public void useGenerator(SqlGenerator sqlGenerator) {
        this.sqlGenerator = sqlGenerator;
    }

    /**
     * 设置意图解析器。
     *
     * @param intentResolver 解析器
     */
    public void useIntentResolver(IntentResolver intentResolver) {
        this.intentResolver = intentResolver;
    }

    /**
     * 分析一个提问。
     *
     * @param question 提问
     * @param metricName 指标名；可空
     * @param table 主表
     * @param dimension 维度；可空
     * @param filters 额外过滤
     * @return 响应
     */
    public AnalysisResponse analyze(
            String question, String metricName, String table, String dimension, List<String> filters) {
        TrajectoryRecorder recorder = new TrajectoryRecorder();
        QueryIntent explicit = new QueryIntent(
                metricName, table, dimension, filters, registry.columns(table));
        ResolvedIntent resolved = intentResolver.resolve(question, explicit);
        QueryIntent intent = resolved.intent();
        recorder.mark(Trajectory.Step.INTENT_RESOLVED);

        ContextAssembler assembler = new ContextAssembler(registry);
        var context = assembler.assemble(question);
        recorder.mark(Trajectory.Step.CONTEXT_ASSEMBLED);

        Optional<MetricDefinition> metric = intent.metric() == null
                ? Optional.empty()
                : registry.metric(intent.metric());

        GeneratorAgent generator = new GeneratorAgent(registry, sqlGenerator, executor);
        String sql = generator.generateSql(question, intent, context);
        recorder.mark(Trajectory.Step.SQL_GENERATED);

        // 执行前门禁：强制过滤、语句类型、可解析性。失败则绝不执行。
        GateResult before = gate.checkBeforeExecution(sql, metric.orElse(null));
        recorder.mark(Trajectory.Step.GATE_CHECKED);
        if (metric.isPresent() && !metric.get().requiredFilters().isEmpty()) {
            recorder.mark(Trajectory.Step.REQUIRED_FILTER_CHECKED);
        }
        if (!before.passed()) {
            recorder.mark(Trajectory.Step.SQL_BLOCKED);
            AnalysisArtifact blocked = new AnalysisArtifact(
                    question, sql, new QueryResult(List.of(), List.of(), 0, null), context.tables(), null);
            return respond(blocked, metric, before, new ReviewOpinion(
                    Verdict.FAILED, null, before.reasons(), "修正 SQL 后重试"), recorder, resolved.source());
        }

        AnalysisArtifact artifact = generator.execute(question, sql, intent, context);
        if (!artifact.result().failed()) {
            recorder.mark(Trajectory.Step.SQL_EXECUTED);
        }

        GateResult after = gate.checkAfterExecution(artifact.result());
        GateResult gateResult = after.passed() ? before : after;

        BlindReviewInput input = new BlindReviewInput(
                artifact.question(), metric.orElse(null), artifact.sql(), artifact.result());
        ReviewOpinion rawReview = reviewer.review(input);
        // 结构化比对：口径、数值、维度逐字段核对，而不是看文本里有没有同一个数字。
        StructuredConclusion draft = GeneratorAgent.conclude(
                metric.map(MetricDefinition::name).orElse(null), artifact.result());
        ReviewOpinion opinion;
        if (draft == null) {
            opinion = rawReview.verdict() == Verdict.FAILED
                    ? rawReview
                    : new ReviewOpinion(Verdict.PARTIAL, rawReview.independentConclusion(),
                            List.of("结论中没有可核对的数值"), "补充结论后重审");
        } else {
            StructuredConclusion independent = rawReview.structured() != null
                    ? withMissingFieldsFilled(rawReview.structured(), draft)
                    : new StructuredConclusion(draft.metricName(), draft.values(), draft.dimensions(),
                            draft.assertion(), rawReview.independentConclusion());
            opinion = comparator.compare(draft, independent);
        }
        recorder.mark(Trajectory.Step.BLIND_REVIEWED);
        recorder.mark(Trajectory.Step.CONCLUSION_COMPARED);

        return respond(artifact, metric, gateResult, opinion, recorder, resolved.source());
    }

    private AnalysisResponse respond(
            AnalysisArtifact artifact,
            Optional<MetricDefinition> metric,
            GateResult gateResult,
            ReviewOpinion opinion,
            TrajectoryRecorder recorder,
            IntentSource intentSource) {
        return AnalysisResponse.from(
                artifact,
                metric.map(MetricDefinition::name).orElse(null),
                metric.map(MetricDefinition::expression).orElse(null),
                metric.map(MetricDefinition::requiredFilters).orElse(List.of()),
                gateResult,
                opinion,
                recorder.trajectory(),
                intentSource.name());
    }

    /**
     * 复核对某个字段没有意见时（例如它不知道口径名），不因此判为不一致。
     *
     * <p>只有复核明确给出不同值才算冲突；缺失字段用草稿的值补齐。
     *
     * @param independent 复核结论
     * @param draft 草稿结论
     * @return 补齐后的复核结论
     */
    private StructuredConclusion withMissingFieldsFilled(StructuredConclusion independent, StructuredConclusion draft) {
        String metricName = independent.metricName() == null ? draft.metricName() : independent.metricName();
        var assertion = independent.assertion() == AssertionType.UNKNOWN
                ? draft.assertion() : independent.assertion();
        return new StructuredConclusion(metricName, independent.values(), independent.dimensions(),
                assertion, independent.displayText());
    }

    public SemanticRegistry registry() {
        return registry;
    }
}
