package com.example.dataagent.eval.adapter;

import com.example.dataagent.eval.BaselineComparison;
import java.util.List;
import java.util.Map;

/**
 * 平台 Eval 报告：对齐 {@code EvalReport} 的空集门禁与基线比较口径。
 *
 * <p>为什么空集有独立结论：「所有样本都通过」在空集合上逻辑为真，
 * 但会让质量门禁在从未运行过的样本集上放行。
 *
 * @param datasetVersion 数据集版本
 * @param total 样本总数
 * @param passed 通过数
 * @param samples 脱敏样本
 * @param judgments 逐条判定
 * @param comparison 相对基线的比较结果
 */
public record PlatformEvalReport(
        String datasetVersion,
        int total,
        int passed,
        List<PlatformEvalSample> samples,
        List<PlatformJudgeResult> judgments,
        BaselineComparison.Result comparison) {

    public static final String METRIC_PASS_RATE = "case_pass_rate";

    public PlatformEvalReport {
        if (datasetVersion == null || datasetVersion.isBlank()) {
            throw new IllegalArgumentException("评估数据集版本不能为空");
        }
        samples = samples == null ? List.of() : List.copyOf(samples);
        judgments = judgments == null ? List.of() : List.copyOf(judgments);
        if (total < 0 || passed < 0 || passed > total) {
            throw new IllegalArgumentException("样本统计数字不自洽");
        }
    }

    /** 报告结论：空集、全通过、存在失败。 */
    public enum Verdict {
        /** 没有样本：不能据此判断质量。 */
        NO_SAMPLES,
        /** 全部通过。 */
        ALL_PASSED,
        /** 存在失败。 */
        HAS_FAILURES
    }

    /** 计算结论。 */
    public Verdict verdict() {
        if (total == 0) {
            return Verdict.NO_SAMPLES;
        }
        return passed == total ? Verdict.ALL_PASSED : Verdict.HAS_FAILURES;
    }

    /** 是否可用于放行：只有有样本且全部通过才算通过。 */
    public boolean acceptable() {
        return verdict() == Verdict.ALL_PASSED;
    }

    /** 逐条判定索引，供上层按样本定位理由。 */
    public Map<String, PlatformJudgeResult> judgmentBySample() {
        java.util.LinkedHashMap<String, PlatformJudgeResult> result = new java.util.LinkedHashMap<>();
        for (int i = 0; i < Math.min(samples.size(), judgments.size()); i++) {
            result.put(samples.get(i).sampleId(), judgments.get(i));
        }
        return result;
    }
}
