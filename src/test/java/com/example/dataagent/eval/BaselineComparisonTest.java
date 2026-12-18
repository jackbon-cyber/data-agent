package com.example.dataagent.eval;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import org.junit.jupiter.api.Test;

class BaselineComparisonTest {

    private BaselineEvaluator.CaseOutcome outcome(String id, boolean passed) {
        return new BaselineEvaluator.CaseOutcome(id, passed, "sql", passed, passed ? List.of() : List.of("失败"));
    }

    private BaselineEvaluator.Report report(BaselineEvaluator.CaseOutcome... outcomes) {
        int passed = (int) java.util.Arrays.stream(outcomes)
                .filter(BaselineEvaluator.CaseOutcome::passed).count();
        return new BaselineEvaluator.Report("m", outcomes.length, passed, List.of(outcomes));
    }

    @Test
    void noBaselineIsIncomparable() {
        // 没有基线时不得宣称改进。
        BaselineComparison.Result result = BaselineComparison.compare(
                null, report(outcome("C1", true)));
        assertEquals(BaselineComparison.Verdict.INCOMPARABLE, result.verdict());
    }

    @Test
    void lowerRateIsRegression() {
        BaselineComparison.Result result = BaselineComparison.compare(
                report(outcome("C1", true), outcome("C2", true)),
                report(outcome("C1", true), outcome("C2", false)));
        assertEquals(BaselineComparison.Verdict.REGRESSED, result.verdict());
        assertTrue(result.blocks());
        assertEquals(List.of("C2"), result.newlyFailing());
    }

    @Test
    void sameRateButSwappedCaseIsRegression() {
        // 总体一样但换了失败对象，也是回退。
        BaselineComparison.Result result = BaselineComparison.compare(
                report(outcome("C1", true), outcome("C2", false)),
                report(outcome("C1", false), outcome("C2", true)));
        assertEquals(BaselineComparison.Verdict.REGRESSED, result.verdict());
        assertEquals(List.of("C1"), result.newlyFailing());
    }

    @Test
    void higherRateIsImprovement() {
        BaselineComparison.Result result = BaselineComparison.compare(
                report(outcome("C1", false), outcome("C2", true)),
                report(outcome("C1", true), outcome("C2", true)));
        assertEquals(BaselineComparison.Verdict.IMPROVED, result.verdict());
        assertFalse(result.blocks());
    }

    @Test
    void identicalIsUnchanged() {
        BaselineComparison.Result result = BaselineComparison.compare(
                report(outcome("C1", true)), report(outcome("C1", true)));
        assertEquals(BaselineComparison.Verdict.UNCHANGED, result.verdict());
    }
}
