package com.example.dataagent.gate;

import com.example.dataagent.generate.AnalysisArtifact;
import com.example.dataagent.generate.QueryResult;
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
 *
 * <p>为什么分两段：语法与口径只需要 SQL，数据完整性需要结果。
 * 合成一段会让强制过滤检查被推迟到执行之后，那时错误已经发生。
 */
public class SqlGate {

    /**
     * 执行前的检查：只看 SQL 本身。
     *
     * @param sql 待执行 SQL
     * @param metric 本次使用的指标口径；可空
     * @return 通过或失败，失败时带具体原因
     */
    public GateResult checkBeforeExecution(String sql, MetricDefinition metric) {
        List<GateIssue> issues = new ArrayList<>();
        List<String> reasons = new ArrayList<>();

        if (sql == null || sql.isBlank()) {
            issues.add(GateIssue.INCOMPLETE_ARTIFACT);
            reasons.add("缺少 SQL");
            return new GateResult(false, issues, reasons);
        }

        StatementWhitelist.WhitelistResult whitelist = StatementWhitelist.check(sql);
        if (!whitelist.allowed()) {
            reasons.add(whitelist.reason());
            issues.add(whitelist.reason().contains("单条") ? GateIssue.MULTIPLE_STATEMENTS
                    : whitelist.reason().contains(StatementWhitelist.MESSAGE_ONLY_SELECT)
                            ? GateIssue.NON_QUERY_STATEMENT
                            : GateIssue.UNPARSABLE_SQL);
            return new GateResult(false, issues, reasons);
        }

        Statement statement = whitelist.statement();
        if (metric != null) {
            for (String filter : metric.requiredFilters()) {
                if (!AstFilters.contains(statement, filter)) {
                    issues.add(GateIssue.MISSING_REQUIRED_FILTER);
                    reasons.add("缺少口径要求的强制过滤：" + filter);
                }
            }
        }
        return issues.isEmpty() ? GateResult.pass() : new GateResult(false, issues, reasons);
    }

    /**
     * 执行后的检查：只看结果。
     *
     * @param result 执行结果
     * @return 通过或失败，失败时带具体原因
     */
    public GateResult checkAfterExecution(QueryResult result) {
        List<GateIssue> issues = new ArrayList<>();
        List<String> reasons = new ArrayList<>();

        if (result == null) {
            issues.add(GateIssue.INCOMPLETE_ARTIFACT);
            reasons.add("缺少查询结果");
        } else if (result.failed()) {
            issues.add(GateIssue.EXECUTION_FAILED);
            reasons.add("执行失败：" + result.error());
        } else if (result.isEmpty()) {
            // 空结果最危险：模型会对着零行数据写出一段合理结论。
            issues.add(GateIssue.EMPTY_RESULT);
            reasons.add("查询成功但结果为空，不能据此写结论");
        } else if (result.truncated()) {
            // 被截断的数据看起来完全正常，必须显式失败。
            issues.add(GateIssue.ROW_LIMIT_EXCEEDED);
            reasons.add("结果达到最大行数上限并被截断，不是完整数据");
        }
        return issues.isEmpty() ? GateResult.pass() : new GateResult(false, issues, reasons);
    }

    /**
     * 检查一次生成的产物：组合执行前与执行后两段，兼容旧调用。
     *
     * @param artifact 生成产物
     * @param metric 本次使用的指标口径；可空
     * @return 通过或失败，失败时带具体原因
     */
    public GateResult check(AnalysisArtifact artifact, MetricDefinition metric) {
        GateResult before = checkBeforeExecution(artifact.sql(), metric);
        if (!before.passed()) {
            return before;
        }
        return checkAfterExecution(artifact.result());
    }
}
