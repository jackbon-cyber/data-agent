package com.example.dataagent.eval;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * 与基线比较，判断这次是变好、变坏还是持平。
 *
 * <p>为什么必须比较：孤立的分数没有意义。没有基线时，
 * 「分数很好看但线上照样错」是常态。
 */
public final class BaselineComparison {

    /** 比较结论。 */
    public enum Verdict {
        /** 高于基线。 */
        IMPROVED,
        /** 与基线相同。 */
        UNCHANGED,
        /** 低于基线。 */
        REGRESSED,
        /** 没有基线，不可比。 */
        INCOMPARABLE
    }

    private BaselineComparison() {
    }

    /**
     * 一次比较的结果。
     *
     * @param verdict 结论
     * @param baselineRate 基线通过率
     * @param currentRate 本次通过率
     * @param newlyFailing 之前通过、现在失败的用例
     * @param newlyPassing 之前失败、现在通过的用例
     */
    public record Result(
            Verdict verdict,
            double baselineRate,
            double currentRate,
            List<String> newlyFailing,
            List<String> newlyPassing) {

        /** 是否应当阻断合并。 */
        public boolean blocks() {
            return verdict == Verdict.REGRESSED;
        }
    }

    /**
     * 比较两份报告。
     *
     * @param baseline 旧基线；为 null 时不可比
     * @param current 本次
     * @return 结论
     */
    public static Result compare(BaselineEvaluator.Report baseline, BaselineEvaluator.Report current) {
        if (baseline == null) {
            return new Result(Verdict.INCOMPARABLE, 0, current.passRate(), List.of(), List.of());
        }

        Set<String> baselinePassed = passedIds(baseline);
        Set<String> currentPassed = passedIds(current);

        List<String> newlyFailing = new ArrayList<>();
        for (String id : baselinePassed) {
            if (current.outcomes().stream().anyMatch(o -> o.id().equals(id)) && !currentPassed.contains(id)) {
                newlyFailing.add(id);
            }
        }
        List<String> newlyPassing = new ArrayList<>();
        for (String id : currentPassed) {
            if (!baselinePassed.contains(id)) {
                newlyPassing.add(id);
            }
        }

        Verdict verdict;
        if (current.passRate() > baseline.passRate()) {
            verdict = Verdict.IMPROVED;
        } else if (current.passRate() < baseline.passRate() || !newlyFailing.isEmpty()) {
            // 即使总体通过率相同，出现新的失败也必须视为回退。
            verdict = Verdict.REGRESSED;
        } else if (newlyPassing.isEmpty()) {
            verdict = Verdict.UNCHANGED;
        } else {
            verdict = Verdict.IMPROVED;
        }
        return new Result(verdict, baseline.passRate(), current.passRate(), newlyFailing, newlyPassing);
    }

    private static Set<String> passedIds(BaselineEvaluator.Report report) {
        Set<String> ids = new LinkedHashSet<>();
        report.outcomes().stream().filter(BaselineEvaluator.CaseOutcome::passed)
                .forEach(outcome -> ids.add(outcome.id()));
        return ids;
    }
}
