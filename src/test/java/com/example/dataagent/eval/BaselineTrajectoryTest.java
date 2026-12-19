package com.example.dataagent.eval;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.example.dataagent.demo.DemoData;
import com.example.dataagent.generate.GeneratorAgent;
import com.example.dataagent.generate.QueryExecutor;
import com.example.dataagent.generate.TemplateSqlGenerator;
import com.example.dataagent.semantic.SemanticRegistry;
import com.example.dataagent.trajectory.Trajectory;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/**
 * 基线评测必须覆盖盲审与结论比对。
 *
 * <p>为什么不覆盖就等于没测：盲审是「信任」的来源，
 * 它出问题时报告看起来仍然完好。
 */
class BaselineTrajectoryTest {

    private final SemanticRegistry registry = com.example.dataagent.demo.DemoOntology.build();

    @Test
    void baselineTrajectoryIncludesBlindReviewAndComparison() {
        BaselineEvaluator evaluator = new BaselineEvaluator(registry,
                new GeneratorAgent(registry, new TemplateSqlGenerator(), new QueryExecutor(DemoData.create())));
        EvalCase evalCase = EvalCase.of("T001", "有效点击率为什么下降", "有效点击率", "search_event",
                "category", true, List.of("is_test_account"), "轨迹必须含盲审", Difficulty.L2,
                List.of(Trajectory.Step.BLIND_REVIEWED, Trajectory.Step.CONCLUSION_COMPARED));

        BaselineEvaluator.Report report = evaluator.run(List.of(evalCase), "offline");

        assertTrue(report.outcomes().get(0).passed(), String.valueOf(report.outcomes().get(0).reasons()));
    }

    @Test
    void reportGroupsPassRateByDifficulty() {
        BaselineEvaluator evaluator = new BaselineEvaluator(registry,
                new GeneratorAgent(registry, new TemplateSqlGenerator(), new QueryExecutor(DemoData.create())));
        BaselineEvaluator.Report report = evaluator.run(BaselineCases.all(), "offline");

        Map<Difficulty, Double> rates = report.passRateByDifficulty(BaselineCases.all());
        assertTrue(rates.containsKey(Difficulty.L1));
        assertTrue(rates.containsKey(Difficulty.L2));
        assertFalse(rates.isEmpty());
    }
}
