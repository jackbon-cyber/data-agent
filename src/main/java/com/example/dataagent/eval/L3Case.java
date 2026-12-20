package com.example.dataagent.eval;

import java.util.List;
import java.util.Set;

/**
 * 一条 L3 开放探索型用例。
 *
 * <p>为什么不是「提问 + 期望答案」：开放探索没有唯一答案，
 * 只看最终数字会奖励「碰巧对」并掩盖错误的探索路径。
 * 因此断言写在轨迹上：走过哪些阶段、命中了什么、触发了哪些护栏。
 *
 * @param id 编号
 * @param question 初始提问
 * @param metric 指标名，可空
 * @param table 主表
 * @param maxSteps 探索预算（最大步数）
 * @param requiredStages 必须按顺序出现的阶段（子序列匹配，不要求连续）
 * @param requiredHits 轨迹中必须出现的命中项（集合包含，顺序无关）
 * @param requiredGuardrails 必须触发的护栏项
 * @param note 说明
 */
public record L3Case(
        String id,
        String question,
        String metric,
        String table,
        int maxSteps,
        List<String> requiredStages,
        Set<String> requiredHits,
        Set<String> requiredGuardrails,
        String note) {

    public L3Case {
        if (maxSteps <= 0) {
            throw new IllegalArgumentException("探索预算必须为正数，用例：" + id);
        }
        requiredStages = List.copyOf(requiredStages == null ? List.of() : requiredStages);
        requiredHits = Set.copyOf(requiredHits == null ? Set.of() : requiredHits);
        requiredGuardrails = Set.copyOf(requiredGuardrails == null ? Set.of() : requiredGuardrails);
    }
}
