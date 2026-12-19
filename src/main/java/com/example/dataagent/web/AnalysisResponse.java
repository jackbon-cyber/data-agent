package com.example.dataagent.web;

import com.example.dataagent.gate.GateResult;
import com.example.dataagent.generate.AnalysisArtifact;
import com.example.dataagent.generate.QueryResult;
import com.example.dataagent.verify.ReviewOpinion;
import com.example.dataagent.verify.Verdict;
import java.util.List;

/**
 * 一次分析的对外响应。
 *
 * <p>为什么把门禁、复核、产物一起返回：使用者要判断「能不能信」，
 * 只看最终报告是不够的，必须能看见每一步的依据。
 *
 * @param question 原始提问
 * @param metricName 指标名
 * @param metricExpression 指标表达式
 * @param requiredFilters 口径要求的强制过滤
 * @param sql 生成的 SQL
 * @param columns 结果列
 * @param rows 结果行
 * @param draftConclusion 草稿结论
 * @param gatePassed 门禁是否通过
 * @param gateIssues 门禁失败类别
 * @param gateReasons 门禁失败原因
 * @param verdict 复核判定
 * @param reviewConclusion 复核者独立结论
 * @param reviewReasons 复核理由
 * @param nextAction 建议下一步
     * @param trusted 是否可作为可信报告
     * @param trajectory 执行轨迹中的步骤
     * @param intentSource 意图来源：由模型解析还是显式参数
 */
public record AnalysisResponse(
        String question,
        String metricName,
        String metricExpression,
        List<String> requiredFilters,
        String sql,
        List<String> columns,
        List<List<Object>> rows,
        String draftConclusion,
        boolean gatePassed,
        List<String> gateIssues,
        List<String> gateReasons,
        String verdict,
        String reviewConclusion,
        List<String> reviewReasons,
        String nextAction,
        boolean trusted,
        List<String> trajectory,
        String intentSource) {

    /**
     * 由各层结果装配。
     *
     * @param artifact 生成产物
     * @param metricName 指标名
     * @param metricExpression 指标表达式
     * @param requiredFilters 强制过滤
     * @param gate 门禁结论
     * @param opinion 复核结论
     * @param trajectory 执行轨迹
     * @param intentSource 意图来源
     * @return 响应
     */
    public static AnalysisResponse from(
            AnalysisArtifact artifact,
            String metricName,
            String metricExpression,
            List<String> requiredFilters,
            GateResult gate,
            ReviewOpinion opinion,
            com.example.dataagent.trajectory.Trajectory trajectory,
            String intentSource) {
        QueryResult result = artifact.result();
        List<List<Object>> rows = result.rows().stream()
                .map(row -> row.values().values().stream().map(value -> (Object) value).toList())
                .toList();
        // 只有门禁与复核都放行，才允许称之为可信报告。
        boolean trusted = gate.passed() && opinion.verdict() == Verdict.PASSED;
        return new AnalysisResponse(
                artifact.question(),
                metricName,
                metricExpression,
                requiredFilters,
                artifact.sql(),
                result.columns(),
                rows,
                artifact.draftConclusion(),
                gate.passed(),
                gate.issues().stream().map(Enum::name).toList(),
                gate.reasons(),
                opinion.verdict().name(),
                opinion.independentConclusion(),
                opinion.reasons(),
                opinion.nextAction(),
                trusted,
                trajectory.steps().stream().map(Enum::name).toList(),
                intentSource);
    }
}
