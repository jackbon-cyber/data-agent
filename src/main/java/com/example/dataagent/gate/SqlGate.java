package com.example.dataagent.gate;

import com.example.dataagent.generate.AnalysisArtifact;
import com.example.dataagent.semantic.MetricDefinition;
import java.util.ArrayList;
import java.util.List;
import net.sf.jsqlparser.JSQLParserException;
import net.sf.jsqlparser.statement.Statement;

/**
 * 确定性门禁：纯代码，不调用任何模型。
 *
 * <p>为什么必须是纯代码：让模型检查模型，等于让它给自己判卷，
 * 自洽性会让它倾向解释数据而不是怀疑代码。
 */
public class SqlGate {

    /**
     * 检查一次生成的产物。
     *
     * @param artifact 生成产物
     * @param metric 本次使用的指标口径；可空
     * @return 通过或失败，失败时带具体原因
     */
    public GateResult check(AnalysisArtifact artifact, MetricDefinition metric) {
        List<GateIssue> issues = new ArrayList<>();
        List<String> reasons = new ArrayList<>();

        if (artifact.sql() == null || artifact.sql().isBlank()) {
            issues.add(GateIssue.INCOMPLETE_ARTIFACT);
            reasons.add("缺少 SQL");
        }
        if (artifact.result() == null) {
            issues.add(GateIssue.INCOMPLETE_ARTIFACT);
            reasons.add("缺少查询结果");
        }

        Statement statement = null;
        if (artifact.sql() != null && !artifact.sql().isBlank()) {
            try {
                statement = AstFilters.parse(artifact.sql());
            } catch (JSQLParserException e) {
                issues.add(GateIssue.UNPARSABLE_SQL);
                reasons.add("SQL 无法解析：" + e.getMessage());
            }
        }

        if (artifact.result() != null) {
            if (artifact.result().failed()) {
                issues.add(GateIssue.EXECUTION_FAILED);
                reasons.add("执行失败：" + artifact.result().error());
            } else if (artifact.result().isEmpty()) {
                // 空结果最危险：模型会对着零行数据写出一段合理结论。
                issues.add(GateIssue.EMPTY_RESULT);
                reasons.add("查询成功但结果为空，不能据此写结论");
            }
        }

        if (statement != null && metric != null) {
            for (String filter : metric.requiredFilters()) {
                if (!AstFilters.contains(statement, filter)) {
                    issues.add(GateIssue.MISSING_REQUIRED_FILTER);
                    reasons.add("缺少口径要求的强制过滤：" + filter);
                }
            }
        }

        if (issues.isEmpty()) {
            return GateResult.pass();
        }
        return new GateResult(false, issues, reasons);
    }
}
