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
    private BlindReviewer reviewer;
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
     * 替换复核者。
     *
     * <p>为什么可替换：离线确定性复核与在线模型复核是同一角色的两种实现，
     * 测试也需要注入一个只会返回固定结论的复核者来验证比较逻辑。
     *
     * @param reviewer 复核者
     */
    public void useReviewer(BlindReviewer reviewer) {
        this.reviewer = java.util.Objects.requireNonNull(reviewer, "复核者不能为空");
    }

    /**
     * 分析一个提问（默认租户）。
     *
     * <p>只给演示与评测使用：在线请求必须带上真实租户。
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
        return analyze(SemanticRegistry.DEFAULT_TENANT, question, metricName, table, dimension, filters);
    }

    /**
     * 分析一个提问。
     *
     * <p>为什么租户是必填的第一参数：元数据、意图校验与口径解析都依赖它，
     * 少传一次就会静默用到别的租户的定义。
     *
     * @param tenant 请求所属租户
     * @param question 提问
     * @param metricName 指标名；可空
     * @param table 主表
     * @param dimension 维度；可空
     * @param filters 额外过滤
     * @return 响应
     */
    public AnalysisResponse analyze(
            String tenant, String question, String metricName, String table,
            String dimension, List<String> filters) {
        return analyze(tenant, question, metricName, table, dimension, filters, null);
    }

    /**
     * 分析一个提问，并记录各阶段的追踪 span。
     *
     * <p>为什么追踪上下文是参数而不是字段：一个服务实例会并发处理多个请求，
     * 把它放在字段里，两个请求的 span 会互相串台。
     *
     * @param tenant 请求所属租户
     * @param question 提问
     * @param metricName 指标名；可空
     * @param table 主表
     * @param dimension 维度；可空
     * @param filters 额外过滤
     * @param trace 追踪上下文；可空表示不记录 span
     * @return 响应
     */
    public AnalysisResponse analyze(
            String tenant, String question, String metricName, String table,
            String dimension, List<String> filters, TraceContext trace) {
        if (tenant == null || tenant.isBlank()) {
            // 不许回落到默认租户：那正是隔离名存实亡的原因。
            throw new IllegalArgumentException("缺少租户上下文");
        }
        TrajectoryRecorder recorder = new TrajectoryRecorder();
        QueryIntent explicit = new QueryIntent(
                metricName, table, dimension, filters, registry.columns(tenant, table));
        ResolvedIntent resolved;
        TraceContext.Span intentSpan = startSpan(trace, "intent.resolve");
        try {
            resolved = intentResolver.resolve(tenant, question, explicit);
        } finally {
            endSpan(intentSpan);
        }
        QueryIntent intent = resolved.intent();
        recorder.mark(Trajectory.Step.INTENT_RESOLVED);

        ContextAssembler assembler = new ContextAssembler(registry);
        var context = assembler.assemble(tenant, question);
        recorder.mark(Trajectory.Step.CONTEXT_ASSEMBLED);

        Optional<MetricDefinition> metric = intent.metric() == null
                ? Optional.empty()
                : registry.metric(tenant, intent.metric());

        GeneratorAgent generator = new GeneratorAgent(registry, sqlGenerator, executor);
        String sql = generator.generateSql(tenant, question, intent, context);
        recorder.mark(Trajectory.Step.SQL_GENERATED);

        // 执行前门禁：强制过滤、语句类型、可解析性。失败则绝不执行。
        TraceContext.Span gateSpan = startSpan(trace, "gate.before");
        GateResult before;
        try {
            before = gate.checkBeforeExecution(sql, metric.orElse(null));
        } finally {
            endSpan(gateSpan);
        }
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

        TraceContext.Span executeSpan = startSpan(trace, "sql.execute");
        AnalysisArtifact artifact;
        try {
            artifact = generator.execute(question, sql, intent, context);
        } finally {
            endSpan(executeSpan);
        }
        if (!artifact.result().failed()) {
            recorder.mark(Trajectory.Step.SQL_EXECUTED);
        }

        GateResult after = gate.checkAfterExecution(artifact.result());
        GateResult gateResult = after.passed() ? before : after;

        BlindReviewInput input = new BlindReviewInput(
                artifact.question(), metric.orElse(null), artifact.sql(), artifact.result());
        TraceContext.Span reviewSpan = startSpan(trace, "blind.review");
        ReviewOpinion rawReview;
        try {
            rawReview = reviewer.review(input);
        } finally {
            endSpan(reviewSpan);
        }
        // 结构化比对：口径、数值、维度逐字段核对，而不是看文本里有没有同一个数字。
        StructuredConclusion draft = GeneratorAgent.conclude(
                metric.map(MetricDefinition::name).orElse(null), artifact.result());
        ReviewOpinion opinion;
        if (draft == null) {
            opinion = rawReview.verdict() == Verdict.FAILED
                    ? rawReview
                    : new ReviewOpinion(Verdict.PARTIAL, rawReview.independentConclusion(),
                            List.of("结论中没有可核对的数值"), "补充结论后重审");
        } else if (rawReview.structured() == null) {
            // 复核没给结构化结论时不得用草稿补齐：那等于自己跟自己比。
            opinion = new ReviewOpinion(Verdict.PARTIAL, rawReview.independentConclusion(),
                    List.of("复核未给出可核对的结构化结论，无法证明独立性"), "要求复核给出结构化结论后重审");
        } else {
            opinion = comparator.compare(draft, rawReview.structured());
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

    public SemanticRegistry registry() {
        return registry;
    }

    /**
     * 数据源当前是否可用（供就绪探针使用）。
     *
     * @return 能取到连接时为 true
     */
    public boolean databaseReady() {
        return executor.canConnect();
    }

    private static TraceContext.Span startSpan(TraceContext trace, String name) {
        return trace == null ? null : trace.startSpan(name);
    }

    private static void endSpan(TraceContext.Span span) {
        if (span != null) {
            span.end();
        }
    }
}
