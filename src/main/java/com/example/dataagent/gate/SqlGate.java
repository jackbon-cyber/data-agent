package com.example.dataagent.gate;

import com.example.dataagent.generate.AnalysisArtifact;
import com.example.dataagent.generate.QueryResult;
import com.example.dataagent.policy.AstDataAccessPolicy;
import com.example.dataagent.policy.DataAccessPolicy;
import com.example.dataagent.policy.PolicyDecision;
import com.example.dataagent.policy.PolicyViolation;
import com.example.dataagent.semantic.MetricDefinition;
import java.util.ArrayList;
import java.util.List;

/**
 * 确定性门禁：纯代码，不调用任何模型。
 *
 * <p>为什么必须是纯代码：让模型检查模型，等于让它给自己判卷，
 * 自洽性会让它倾向解释数据而不是怀疑代码。
 *
 * <p>为什么分两段：语法与口径只需要 SQL，数据完整性需要结果。
 * 合成一段会让强制过滤检查被推迟到执行之后，那时错误已经发生。
 *
 * <p>为什么委托共享策略：AST 白名单、必需过滤与资源上限是跨 Agent 的底线护栏，
 * 不应在每个工程里重复实现。公开签名保持不变，旧调用方无需修改。
 */
public class SqlGate {

    private final DataAccessPolicy policy;

    /** 使用默认共享 AST 策略。 */
    public SqlGate() {
        this(new AstDataAccessPolicy());
    }

    /**
     * 注入自定义共享策略，便于按租户 SLA 收紧或测试委托行为。
     *
     * @param policy 数据访问策略；不可为空
     */
    public SqlGate(DataAccessPolicy policy) {
        if (policy == null) {
            throw new IllegalArgumentException("数据访问策略不能为空");
        }
        this.policy = policy;
    }

    /**
     * 执行前的检查：只看 SQL 本身。
     *
     * @param sql 待执行 SQL
     * @param metric 本次使用的指标口径；可空
     * @return 通过或失败，失败时带具体原因
     */
    public GateResult checkBeforeExecution(String sql, MetricDefinition metric) {
        List<String> requiredFilters = metric == null ? List.of() : metric.requiredFilters();
        PolicyDecision decision = policy.check(sql, requiredFilters);
        if (decision.allowed()) {
            return GateResult.pass();
        }
        List<GateIssue> issues = new ArrayList<>();
        for (PolicyViolation violation : decision.violations()) {
            issues.add(issueOf(violation));
        }
        return new GateResult(false, issues, decision.reasons());
    }

    /** 把共享策略违规类别映射为既有门禁类别。 */
    private static GateIssue issueOf(PolicyViolation violation) {
        return switch (violation) {
            case UNPARSABLE_SQL -> GateIssue.UNPARSABLE_SQL;
            case NON_QUERY_STATEMENT -> GateIssue.NON_QUERY_STATEMENT;
            case MULTIPLE_STATEMENTS -> GateIssue.MULTIPLE_STATEMENTS;
            case MISSING_REQUIRED_FILTER -> GateIssue.MISSING_REQUIRED_FILTER;
            case RESOURCE_LIMIT_EXCEEDED -> GateIssue.RESOURCE_LIMIT_EXCEEDED;
            case INCOMPLETE_ARTIFACT -> GateIssue.INCOMPLETE_ARTIFACT;
        };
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
