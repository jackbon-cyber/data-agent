package com.example.dataagent;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.example.dataagent.demo.DemoData;
import com.example.dataagent.gate.GateResult;
import com.example.dataagent.gate.SqlGate;
import com.example.dataagent.generate.AnalysisArtifact;
import com.example.dataagent.generate.GeneratorAgent;
import com.example.dataagent.generate.QueryExecutor;
import com.example.dataagent.generate.QueryIntent;
import com.example.dataagent.generate.TemplateSqlGenerator;
import com.example.dataagent.semantic.ContextAssembler;
import com.example.dataagent.semantic.ContextPackage;
import com.example.dataagent.semantic.MetricDefinition;
import com.example.dataagent.semantic.SemanticRegistry;
import com.example.dataagent.verify.BlindReviewInput;
import com.example.dataagent.verify.BlindReviewer;
import com.example.dataagent.verify.ConclusionComparator;
import com.example.dataagent.verify.IndependentReviewer;
import com.example.dataagent.verify.ReviewOpinion;
import com.example.dataagent.verify.Verdict;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * 端到端：提问 → 生成 → 门禁 → 盲审 → 可信报告。
 *
 * <p>并含两条反证：关掉门禁、关掉盲审时质量必须下降，
 * 否则说明它们只是摆设。
 */
class EndToEndTest {

    private SemanticRegistry registry() {
        SemanticRegistry registry = new SemanticRegistry();
        registry.registerObject("search_event", "搜索曝光与点击事件");
        registry.registerMetric(new MetricDefinition(
                "有效点击率",
                "sum(click_uv) / sum(exposure_uv)",
                List.of("is_test_account = 0"),
                List.of("category")));
        return registry;
    }

    private AnalysisArtifact run(QueryIntent intent, String question, SemanticRegistry registry, QueryExecutor executor) {
        ContextPackage context = new ContextAssembler(registry).assemble(question);
        return new GeneratorAgent(registry, new TemplateSqlGenerator(), executor)
                .generate(question, intent, context);
    }

    @Test
    void fullLoopProducesTrustedReport() {
        SemanticRegistry registry = registry();
        QueryExecutor executor = new QueryExecutor(DemoData.create());
        QueryIntent intent = new QueryIntent("有效点击率", "search_event", "category", List.of());

        AnalysisArtifact artifact = run(intent, "有效点击率为什么下降", registry, executor);
        assertFalse(artifact.result().failed(), artifact.result().error());
        assertTrue(artifact.result().rowCount() > 0);

        GateResult gate = new SqlGate().check(artifact, registry.metric("有效点击率").orElseThrow());
        assertTrue(gate.passed(), gate.reasons().toString());

        BlindReviewInput input = new BlindReviewInput(
                artifact.question(), registry.metric("有效点击率").orElseThrow(), artifact.sql(), artifact.result());
        BlindReviewer reviewer = new IndependentReviewer(executor);
        ReviewOpinion finalOpinion = new ConclusionComparator()
                .compare(reviewer.review(input), artifact.draftConclusion());

        assertEquals(Verdict.PASSED, finalOpinion.verdict(), finalOpinion.reasons().toString());
    }

    @Test
    void withoutGateBadQueriesSlipThrough() {
        // 反证：去掉强制过滤，门禁必须拦；没有门禁时它会一路放行。
        SemanticRegistry registry = registry();
        QueryExecutor executor = new QueryExecutor(DemoData.create());
        QueryIntent intentWithoutFilter = new QueryIntent("有效点击率", "search_event", "category", List.of());
        AnalysisArtifact artifact = run(intentWithoutFilter, "有效点击率", registry, executor);

        String sqlWithoutFilter = "select sum(click_uv) / sum(exposure_uv) from search_event group by category";
        AnalysisArtifact unfiltered = new AnalysisArtifact(
                artifact.question(), sqlWithoutFilter, executor.execute(sqlWithoutFilter),
                artifact.tablesUsed(), artifact.draftConclusion());

        GateResult gate = new SqlGate().check(unfiltered, registry.metric("有效点击率").orElseThrow());
        // 没有门禁时这段 SQL 完全「正常」：能跑、有数据、看起来合理。
        assertFalse(unfiltered.result().failed());
        assertFalse(unfiltered.result().isEmpty());
        // 门禁是唯一能发现口径错的地方。
        assertFalse(gate.passed());
    }

    @Test
    void withoutVerifierExaggeratedConclusionIsNotCaught() {
        // 反证：盲审关闭时，夸大的结论没有任何地方会发现。
        SemanticRegistry registry = registry();
        QueryExecutor executor = new QueryExecutor(DemoData.create());
        QueryIntent intent = new QueryIntent("有效点击率", "search_event", "category", List.of());
        AnalysisArtifact artifact = run(intent, "有效点击率为什么下降", registry, executor);

        String exaggerated = "点击率暴跌 99%，所有品类都崩了";

        // 关闭盲审：直接信任草稿。
        assertEquals(Verdict.PASSED, trustDraft(exaggerated).verdict());

        // 开启盲审：数字无法由数据支持，被判部分通过。
        BlindReviewInput input = new BlindReviewInput(
                artifact.question(), registry.metric("有效点击率").orElseThrow(), artifact.sql(), artifact.result());
        ReviewOpinion reviewed = new ConclusionComparator()
                .compare(new IndependentReviewer(executor).review(input), exaggerated);
        assertEquals(Verdict.PARTIAL, reviewed.verdict());
        assertTrue(reviewed.reasons().stream().anyMatch(r -> r.contains("99")));
    }

    @Test
    void gateCatchesEmptyResultEndToEnd() {
        // 查空必须被拦：模型最容易对着零行数据写结论。
        QueryExecutor executor = new QueryExecutor(DemoData.create());
        String sql = "select * from search_event where category = '不存在'";
        AnalysisArtifact artifact = new AnalysisArtifact(
                "不存在的品类", sql, executor.execute(sql), List.of("search_event"), null);
        GateResult gate = new SqlGate().check(artifact, null);
        assertFalse(gate.passed());
    }

    /** 模拟「没有盲审」：草稿说什么就是什么。 */
    private ReviewOpinion trustDraft(String draft) {
        return new ReviewOpinion(Verdict.PASSED, draft, List.of("未复核"), "进入报告");
    }
}
