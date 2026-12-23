package com.example.dataagent.policy;

/**
 * 数据访问策略违规类别，与门禁失败类别一一对应，便于跨 Agent 统一映射。
 */
public enum PolicyViolation {
    /** SQL 无法解析。 */
    UNPARSABLE_SQL,
    /** 不是查询语句。 */
    NON_QUERY_STATEMENT,
    /** 一次提交了多条语句。 */
    MULTIPLE_STATEMENTS,
    /** 缺少口径要求的强制过滤。 */
    MISSING_REQUIRED_FILTER,
    /** 查询复杂度或资源超过上限。 */
    RESOURCE_LIMIT_EXCEEDED,
    /** SQL 为空。 */
    INCOMPLETE_ARTIFACT
}
