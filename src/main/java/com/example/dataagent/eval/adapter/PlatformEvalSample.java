package com.example.dataagent.eval.adapter;

import java.util.Map;

/**
 * 平台 Eval 样本：对齐 {@code EvalDatasetPort.EvalSample} 的契约形状。
 *
 * <p>为什么保留版本与来源元数据：评估结果必须能回答「这是用哪个版本的数据集跑出来的」，
 * 否则两次分数无法比较。
 *
 * @param sampleId 样本标识
 * @param input 脱敏后的输入
 * @param expected 脱敏后的期望结果；空字符串表示开放题
 * @param metadata 样本元数据（含数据集版本、来源用例、模型）
 */
public record PlatformEvalSample(
        String sampleId, String input, String expected, Map<String, String> metadata) {

    public PlatformEvalSample {
        if (sampleId == null || sampleId.isBlank()) {
            throw new IllegalArgumentException("评估样本标识不能为空");
        }
        if (input == null) {
            throw new IllegalArgumentException("评估样本输入不能为空");
        }
        expected = expected == null ? "" : expected;
        metadata = metadata == null ? Map.of() : Map.copyOf(metadata);
    }

    /** 样本是否为开放题。 */
    public boolean openEnded() {
        return expected.isEmpty();
    }
}
