package com.example.dataagent.eval;

/**
 * 探索轨迹上的一步。
 *
 * @param stage 阶段名，取自 {@link L3Trajectory} 中定义的常量
 * @param action 具体动作（人可读）
 * @param detail 细节：命中的维度、指标、护栏原因等，可空
 */
public record L3Step(String stage, String action, String detail) {
}
