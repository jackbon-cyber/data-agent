package com.example.dataagent.verify;

import java.math.BigDecimal;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 结构化结论：可比对的部分都在字段里，文本只用于展示。
 *
 * <p>为什么不用一段字符串：比对时只能靠正则捞数字，
 * 相同数字配不同口径会被误判为一致。
 *
 * @param metricName 口径名
 * @param values 带名字的数值；金额与比例一律 BigDecimal
 * @param dimensions 维度取值，例如品类=餐饮
 * @param assertion 断言类型
 * @param displayText 展示用文本，不参与比对
 */
public record StructuredConclusion(
        String metricName,
        Map<String, BigDecimal> values,
        Map<String, String> dimensions,
        AssertionType assertion,
        String displayText) {

    public StructuredConclusion {
        values = Map.copyOf(values == null ? Map.of() : values);
        // 保留插入顺序，便于稳定的展示与比较。
        dimensions = java.util.Collections.unmodifiableMap(
                new LinkedHashMap<>(dimensions == null ? Map.of() : dimensions));
    }

    /** 是否含至少一个数值；没有数值的结论不可信。 */
    public boolean hasValues() {
        return !values.isEmpty();
    }
}
