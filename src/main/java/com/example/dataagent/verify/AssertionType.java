package com.example.dataagent.verify;

/**
 * 结论的断言类型。
 *
 * <p>为什么要区分：同样的数值，「下降了」与「占比最高」是两种完全不同的判断，
 * 只比数字会把它们当成一致。
 */
public enum AssertionType {
    /** 指标下降。 */
    DECREASE,
    /** 指标上升。 */
    INCREASE,
    /** 某个维度占比最高。 */
    TOP_SHARE,
    /** 数值等于某个值。 */
    EQUALS,
    /** 无法归类。 */
    UNKNOWN
}
