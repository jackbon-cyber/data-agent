package com.example.dataagent.feedback;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.example.dataagent.eval.BaselineEvaluator;
import com.example.dataagent.store.FeedbackStore;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class FeedbackLoopTest {

    private BaselineEvaluator.Report report(List<BaselineEvaluator.CaseOutcome> outcomes) {
        int passed = (int) outcomes.stream().filter(BaselineEvaluator.CaseOutcome::passed).count();
        return new BaselineEvaluator.Report("test-model", outcomes.size(), passed, outcomes);
    }

    @Test
    void onlyFailuresAreAbsorbed(@TempDir Path dir) {
        FeedbackStore store = new FeedbackStore(dir.resolve("feedback"));
        FeedbackLoop loop = new FeedbackLoop(store);

        FeedbackLoop.Outcome outcome = loop.absorb("t1", report(List.of(
                new BaselineEvaluator.CaseOutcome("C1", true, "select 1", true, List.of()),
                new BaselineEvaluator.CaseOutcome("C2", false, "select 2", false, List.of("缺少口径要求的强制过滤")))));

        assertEquals(1, outcome.casesSaved());
        assertEquals(1, store.loadCases("t1").size());
    }

    @Test
    void generatedPatchesAreNotEffectiveUntilApproved(@TempDir Path dir) {
        // 自动改口径会污染底座，所以只能待审批。
        FeedbackStore store = new FeedbackStore(dir.resolve("feedback"));
        FeedbackLoop loop = new FeedbackLoop(store);

        loop.absorb("t1", report(List.of(
                new BaselineEvaluator.CaseOutcome("C2", false, "select 2", false, List.of("缺少强制过滤")))));

        assertTrue(store.loadApprovedPatches("t1").isEmpty());
        assertTrue(store.approvePatch("t1", 1));
        assertEquals(1, store.loadApprovedPatches("t1").size());
    }

    @Test
    void metricFailuresMapToMetricCategory(@TempDir Path dir) {
        FeedbackStore store = new FeedbackStore(dir.resolve("feedback"));
        FeedbackLoop loop = new FeedbackLoop(store);
        FeedbackLoop.Outcome outcome = loop.absorb("t1", report(List.of(
                new BaselineEvaluator.CaseOutcome("C3", false, "select 3", true, List.of("缺少强制过滤")))));

        assertEquals("metric", outcome.patches().get(0).target());
        assertFalse(outcome.patches().get(0).effective());
    }

    @Test
    void passingReportSavesNothing(@TempDir Path dir) {
        FeedbackStore store = new FeedbackStore(dir.resolve("feedback"));
        FeedbackLoop.Outcome outcome = new FeedbackLoop(store).absorb("t1", report(List.of(
                new BaselineEvaluator.CaseOutcome("C1", true, "select 1", true, List.of()))));

        assertEquals(0, outcome.casesSaved());
        assertTrue(store.loadCases("t1").isEmpty());
    }
}

