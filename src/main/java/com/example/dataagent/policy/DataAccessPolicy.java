package com.example.dataagent.policy;

import java.util.ArrayList;
import java.util.List;
import net.sf.jsqlparser.statement.Statement;

/**
 * 共享数据访问策略接口：所有 SQL Agent 必须通过此接口做执行前检查。
 *
 * <p>为什么抽象成接口：不同部署可注入更严格的租户/列级策略实现，
 * 但不许绕过「单 SELECT + 必需过滤 + 资源上限」这组底线。
 */
public interface DataAccessPolicy {

    /**
     * 执行前检查 SQL。
     *
     * @param sql 待执行 SQL
     * @param requiredFilters 口径与租户要求的强制过滤条件
     * @return 通过或带具体原因的拒绝结论
     */
    PolicyDecision check(String sql, List<String> requiredFilters);

    /** 默认最大表/子查询引用数。 */
    int DEFAULT_MAX_TABLE_REFERENCES = QueryComplexity.MAX_TABLE_REFERENCES;
}
