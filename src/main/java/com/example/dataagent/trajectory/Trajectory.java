package com.example.dataagent.trajectory;

import java.util.List;

/**
 * 一次分析的执行轨迹：走过哪些步骤，结果如何。
 *
 * <p>为什么需要轨迹：只看最终数字无法区分「算对了」与「碰巧对了」。
 * 例如结论正确但从未做维度下钻，下一次换个数据就会错。
 *
 * @param steps 步骤
 */
public record Trajectory(List<Step> steps) {

    /** 执行过程中的一个步骤。 */
    public enum Step {
        /** 解析指标与表。 */
        INTENT_RESOLVED,
        /** 装配语义上下文。 */
        CONTEXT_ASSEMBLED,
        /** 生成 SQL。 */
        SQL_GENERATED,
        /** 执行前门禁未通过，SQL 未被执行。 */
        SQL_BLOCKED,
        /** 执行 SQL。 */
        SQL_EXECUTED,
        /** 门禁检查。 */
        GATE_CHECKED,
        /** 强制过滤核对。 */
        REQUIRED_FILTER_CHECKED,
        /** 独立复核。 */
        BLIND_REVIEWED,
        /** 结论与数据比对。 */
        CONCLUSION_COMPARED
    }

    public Trajectory {
        steps = List.copyOf(steps == null ? List.of() : steps);
    }

    /**
     * 是否走过某一步。
     *
     * @param step 步骤
     * @return 是否出现
     */
    public boolean contains(Step step) {
        return steps.contains(step);
    }

    /**
     * 缺少的步骤。
     *
     * @param required 必需的步骤
     * @return 缺失的步骤
     */
    public List<Step> missing(List<Step> required) {
        return required.stream().filter(step -> !steps.contains(step)).toList();
    }
}
