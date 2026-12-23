package com.example.dataagent.policy;

import com.example.dataagent.gate.AstFilters;
import com.example.dataagent.gate.StatementWhitelist;
import java.util.ArrayList;
import java.util.List;
import net.sf.jsqlparser.statement.Statement;

/**
 * 基于 JSqlParser 语法树的默认数据访问策略。
 *
 * <p>为什么完全依赖语法树：注释、别名、大小写与括号会让字符串匹配误判；
 * 这里挡的是写库与口径越权，必须确定性判定。
 * <p>为什么分段拒绝：白名单不通过时立刻返回，避免把不可解析的语句继续做过滤匹配。
 */
public class AstDataAccessPolicy implements DataAccessPolicy {

    private final int maxTableReferences;

    /** 使用默认资源上限。 */
    public AstDataAccessPolicy() {
        this(DEFAULT_MAX_TABLE_REFERENCES);
    }

    /**
     * 指定资源上限，便于按租户 SLA 收紧。
     *
     * @param maxTableReferences 最大表/子查询引用数
     */
    public AstDataAccessPolicy(int maxTableReferences) {
        if (maxTableReferences < 1) {
            throw new IllegalArgumentException("资源上限必须大于 0");
        }
        this.maxTableReferences = maxTableReferences;
    }

    @Override
    public PolicyDecision check(String sql, List<String> requiredFilters) {
        if (sql == null || sql.isBlank()) {
            return PolicyDecision.deny(PolicyViolation.INCOMPLETE_ARTIFACT, "缺少 SQL");
        }
        StatementWhitelist.WhitelistResult whitelist = StatementWhitelist.check(sql);
        if (!whitelist.allowed()) {
            return PolicyDecision.deny(violationOf(whitelist.reason()), whitelist.reason());
        }
        Statement statement = whitelist.statement();
        List<PolicyViolation> violations = new ArrayList<>();
        List<String> reasons = new ArrayList<>();

        if (requiredFilters != null) {
            for (String filter : requiredFilters) {
                if (filter != null && !filter.isBlank() && !AstFilters.contains(statement, filter)) {
                    violations.add(PolicyViolation.MISSING_REQUIRED_FILTER);
                    reasons.add("缺少口径要求的强制过滤：" + filter);
                }
            }
        }
        for (String reason : QueryComplexity.check(statement, maxTableReferences)) {
            violations.add(PolicyViolation.RESOURCE_LIMIT_EXCEEDED);
            reasons.add(reason);
        }
        return violations.isEmpty()
                ? PolicyDecision.pass() : new PolicyDecision(false, violations, reasons);
    }

    /** 把白名单原因映射为规范违规类别。 */
    private static PolicyViolation violationOf(String reason) {
        if (reason.contains("单条")) {
            return PolicyViolation.MULTIPLE_STATEMENTS;
        }
        if (reason.contains(StatementWhitelist.MESSAGE_ONLY_SELECT)) {
            return PolicyViolation.NON_QUERY_STATEMENT;
        }
        return PolicyViolation.UNPARSABLE_SQL;
    }
}
