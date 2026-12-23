package com.example.dataagent.eval.adapter;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.example.dataagent.eval.BaselineComparison;
import com.example.dataagent.eval.BaselineEvaluator;
import java.util.List;
import org.junit.jupiter.api.Test;

/** 平台 Eval 契约适配：happy path 与空集、不可比、越界、脱敏失败路径。 */
class PlatformEvalAdapterTest {

    private final PlatformEvalAdapter adapter = new PlatformEvalAdapter();

    private BaselineEvaluator.Report report(List<BaselineEvaluator.CaseOutcome> outcomes) {
        int passed = (int) outcomes.stream().filter(BaselineEvaluator.CaseOutcome::passed).count();
        return new BaselineEvaluator.Report("model-v1", outcomes.size(), passed, outcomes);
    }

    @Test
    void exportsVersionedRedactedSamplesAndJudgments() {
        BaselineEvaluator.Report source = report(List.of(
                new BaselineEvaluator.CaseOutcome("C1", true, "select * from t", true, List.of()),
                new BaselineEvaluator.CaseOutcome("C2", false, "select 2", false, List.of("缺少强制过滤"))));

        PlatformEvalReport exported = adapter.export("baseline-1", source, null);
        assertEquals("baseline-1", exported.datasetVersion());
        assertEquals(2, exported.samples().size());
        assertEquals(2, exported.judgments().size());
        assertEquals(PlatformEvalReport.Verdict.HAS_FAILURES, exported.verdict());
        assertFalse(exported.acceptable());
        assertEquals(BaselineComparison.Verdict.INCOMPARABLE, exported.comparison().verdict());
        assertTrue(exported.judgments().stream().allMatch(j -> j.reason() != null && !j.reason().isBlank()));
        assertTrue(exported.judgments().stream().allMatch(j -> j.score() >= 0.0 && j.score() <= 1.0));
    }

    @Test
    void redactsSensitiveValuesInExportedSamples() {
        BaselineEvaluator.Report source = report(List.of(new BaselineEvaluator.CaseOutcome(
                "C1", true, "select * from t where email = 'alice@example.com' and phone = '13800138000'",
                true, List.of())));

        PlatformEvalReport exported = adapter.export("v1", source, null);
        String serialized = exported.samples().get(0).input();
        assertFalse(serialized.contains("alice@example.com"));
        assertFalse(serialized.contains("13800138000"));
    }

    @Test
    void emptySampleSetIsNeverAcceptable() {
        PlatformEvalReport exported = adapter.export("v1", report(List.of()), null);
        assertEquals(PlatformEvalReport.Verdict.NO_SAMPLES, exported.verdict());
        assertFalse(exported.acceptable());
    }

    @Test
    void blankDatasetVersionIsRejected() {
        assertThrows(IllegalArgumentException.class,
                () -> adapter.export("  ", report(List.of()), null));
    }

    @Test
    void baselineComparisonDetectsRegression() {
        BaselineEvaluator.Report baseline = report(List.of(
                new BaselineEvaluator.CaseOutcome("C1", true, "select 1", true, List.of()),
                new BaselineEvaluator.CaseOutcome("C2", true, "select 2", true, List.of())));
        BaselineEvaluator.Report current = report(List.of(
                new BaselineEvaluator.CaseOutcome("C1", true, "select 1", true, List.of()),
                new BaselineEvaluator.CaseOutcome("C2", false, "select 2", false, List.of("缺少强制过滤"))));

        PlatformEvalReport exported = adapter.export("v2", current, baseline);
        assertEquals(BaselineComparison.Verdict.REGRESSED, exported.comparison().verdict());
        assertTrue(exported.comparison().blocks());
    }

    @Test
    void outOfRangeScoreIsRejected() {
        assertThrows(IllegalArgumentException.class,
                () -> new PlatformJudgeResult("accuracy", 1.5, "越界分数", true));
    }
}
