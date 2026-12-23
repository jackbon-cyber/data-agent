package com.example.dataagent.eval.adapter;

/**
 * 平台判定结果：对齐 {@code EvalJudgePort.JudgeResult} 的契约形状。
 *
 * <p>为什么强制分数落在 [0,1] 且理由非空：只给数字的判定器无法诊断与改进，
 * 不同量纲的分数也不能聚合。
 *
 * @param metric 指标名
 * @param score 归一化分数 [0,1]
 * @param reason 非空判定理由
 * @param passed 是否通过
 */
public record PlatformJudgeResult(String metric, double score, String reason, boolean passed) {

    public static final double MIN_SCORE = 0.0d;
    public static final double MAX_SCORE = 1.0d;

    public PlatformJudgeResult {
        if (metric == null || metric.isBlank()) {
            throw new IllegalArgumentException("判定指标名不能为空");
        }
        if (Double.isNaN(score) || score < MIN_SCORE || score > MAX_SCORE) {
            throw new IllegalArgumentException("判定分数必须落在 [0, 1] 区间: " + score);
        }
        if (reason == null || reason.isBlank()) {
            throw new IllegalArgumentException("判定理由不能为空");
        }
        metric = metric.trim();
        reason = reason.trim();
    }
}
