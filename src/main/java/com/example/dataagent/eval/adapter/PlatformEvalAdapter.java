package com.example.dataagent.eval.adapter;

import com.example.dataagent.eval.BaselineComparison;
import com.example.dataagent.eval.BaselineEvaluator;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 把 `data-agent` 的基线评测报告映射为平台 Eval 端口契约形状。
 *
 * <p>为什么单独做适配层：让业务代码不感知平台类型，跨平台真集成时只替换本层，
 * 不需要改动 `BaselineEvaluator` 或 `FeedbackLoop`。
 */
public class PlatformEvalAdapter {

    /** 默认判定指标名。 */
    public static final String DEFAULT_METRIC = PlatformEvalReport.METRIC_PASS_RATE;

    /**
     * 导出带版本、脱敏与基线比较的平台报告。
     *
     * @param datasetVersion 数据集版本；不可为空
     * @param source 本地基线评测报告
     * @param baseline 对比基线；为空时标记不可比
     * @return 平台 Eval 报告
     */
    public PlatformEvalReport export(String datasetVersion,
                                     BaselineEvaluator.Report source,
                                     BaselineEvaluator.Report baseline) {
        if (datasetVersion == null || datasetVersion.isBlank()) {
            throw new IllegalArgumentException("评估数据集版本不能为空");
        }
        if (source == null) {
            throw new IllegalArgumentException("评测报告不能为空");
        }
        List<PlatformEvalSample> samples = new ArrayList<>();
        List<PlatformJudgeResult> judgments = new ArrayList<>();
        for (BaselineEvaluator.CaseOutcome outcome : source.outcomes()) {
            samples.add(toSample(datasetVersion, source.model(), outcome));
            judgments.add(toJudgment(outcome));
        }
        BaselineComparison.Result comparison = BaselineComparison.compare(baseline, source);
        return new PlatformEvalReport(datasetVersion.trim(), source.total(), source.passed(),
                samples, judgments, comparison);
    }

    private static PlatformEvalSample toSample(String version, String model,
                                               BaselineEvaluator.CaseOutcome outcome) {
        Map<String, String> metadata = new LinkedHashMap<>();
        metadata.put("dataset_version", version.trim());
        metadata.put("model", model == null ? "" : model);
        metadata.put("gate_passed", String.valueOf(outcome.gatePassed()));
        return new PlatformEvalSample(
                outcome.id(),
                DefaultRedactor.redact(outcome.sql()),
                "",
                metadata);
    }

    private static PlatformJudgeResult toJudgment(BaselineEvaluator.CaseOutcome outcome) {
        double score = outcome.passed() ? 1.0d : 0.0d;
        String reason = outcome.passed()
                ? "门禁与轨迹检查全部通过"
                : "失败原因：" + DefaultRedactor.redact(String.join("; ", outcome.reasons()));
        return new PlatformJudgeResult(DEFAULT_METRIC, score, reason, outcome.passed());
    }
}
