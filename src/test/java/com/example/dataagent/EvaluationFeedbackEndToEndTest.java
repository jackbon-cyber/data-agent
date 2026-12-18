package com.example.dataagent;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.example.dataagent.demo.DemoData;
import com.example.dataagent.demo.DemoOntology;
import com.example.dataagent.eval.BaselineEvaluator;
import com.example.dataagent.eval.EvalCase;
import com.example.dataagent.feedback.FeedbackLoop;
import com.example.dataagent.generate.GeneratorAgent;
import com.example.dataagent.generate.QueryExecutor;
import com.example.dataagent.generate.TemplateSqlGenerator;
import com.example.dataagent.semantic.SemanticRegistry;
import com.example.dataagent.store.FeedbackStore;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * 端到端：失败用例必须真的流回存储并产生待审批规则。
 *
 * <p>为什么需要一个「注定失败」的用例：全部通过时回流什么都不写，
 * 那样只能证明它没坏，不能证明它在失败时工作。
 */
class EvaluationFeedbackEndToEndTest {

    @Test
    void failingCaseFlowsIntoStore(@TempDir Path dir) {
        SemanticRegistry registry = DemoOntology.build();
        QueryExecutor executor = new QueryExecutor(DemoData.create());
        BaselineEvaluator evaluator = new BaselineEvaluator(
                registry, new GeneratorAgent(registry, new TemplateSqlGenerator(), executor));

        // 要求 SQL 必须包含一个不可能出现的片段，从而必然失败。
        EvalCase impossible = EvalCase.of("X001", "有效点击率", "有效点击率", "search_event", "category",
                true, List.of("this_fragment_can_never_appear"), "故意失败");

        BaselineEvaluator.Report report = evaluator.run(List.of(impossible), "test");
        assertEquals(1, report.total());
        assertEquals(0, report.passed());

        FeedbackStore store = new FeedbackStore(dir.resolve("feedback"));
        FeedbackLoop.Outcome outcome = new FeedbackLoop(store).absorb("t1", report);

        assertEquals(1, outcome.casesSaved());
        assertEquals(1, store.loadCases("t1").size());
        // 规则必须待审批，不能自动生效。
        assertTrue(store.loadApprovedPatches("t1").isEmpty());
        assertEquals(1, outcome.patches().size());
        assertFalse(outcome.patches().get(0).effective());
    }
}
