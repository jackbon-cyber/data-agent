package com.example.dataagent.gate;

/**
 * 门禁失败的类别。
 *
 * <p>为什么分类而不是只给布尔：报告「哪里不对」才能改进，
 * 只说「失败」等于把问题丢回给人猜。
 */
public enum GateIssue {
    /** SQL 无法解析。 */
    UNPARSABLE_SQL,
    /** 执行失败。 */
    EXECUTION_FAILED,
    /** 结果为空。 */
    EMPTY_RESULT,
    /** 缺少口径要求的强制过滤。 */
    MISSING_REQUIRED_FILTER,
    /** 产物不齐全。 */
    INCOMPLETE_ARTIFACT
}
