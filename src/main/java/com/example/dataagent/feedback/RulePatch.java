package com.example.dataagent.feedback;

/**
 * 由错题产生的规则补充。
 *
 * <p>为什么需要审批状态：自动改口径会让错误规则被立刻用于生成，
 * 一条误判的错题就能污染整个语义底座。
 *
 * @param target 目标：metric / gate / template
 * @param description 补充内容
 * @param sourceFailure 来源错题的提问
 * @param approved 是否已批准
 */
public record RulePatch(
        String target,
        String description,
        String sourceFailure,
        boolean approved) {

    /**
     * 生成一条待审批的补充。
     *
     * @param target 目标
     * @param description 内容
     * @param sourceFailure 来源
     * @return 未批准状态
     */
    public static RulePatch pending(String target, String description, String sourceFailure) {
        return new RulePatch(target, description, sourceFailure, false);
    }

    /**
     * 审批通过。
     *
     * @return 已批准的新记录
     */
    public RulePatch approve() {
        return new RulePatch(target, description, sourceFailure, true);
    }

    /**
     * 是否可用于生成：未批准的规则不生效。
     *
     * @return 是否生效
     */
    public boolean effective() {
        return approved;
    }
}
