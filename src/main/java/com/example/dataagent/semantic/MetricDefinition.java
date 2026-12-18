package com.example.dataagent.semantic;

import java.util.List;

/**
 * 指标口径：含义、表达式、分子分母来源、强制过滤、维度枚举。
 *
 * <p>为什么强制过滤是一等字段：同一个 CTR 在不同视角下分子分母与过滤都不同。
 * SQL 语法完全正确、业务含义已经错了，是数据分析最常见也最难发现的失败。
 *
 * @param name 指标名
 * @param expression 计算表达式，例如 {@code click_uv / exposure_uv}
 * @param requiredFilters 强制过滤，例如 {@code is_test_account = 0}
 * @param dimensions 可下钻的维度
 */
public record MetricDefinition(
        String name,
        String expression,
        List<String> requiredFilters,
        List<String> dimensions) {

    public MetricDefinition {
        if (name == null || name.isBlank()) {
            throw new IllegalArgumentException("指标必须有名字");
        }
        if (expression == null || expression.isBlank()) {
            throw new IllegalArgumentException("指标 " + name + " 必须有表达式");
        }
        requiredFilters = List.copyOf(requiredFilters == null ? List.of() : requiredFilters);
        dimensions = List.copyOf(dimensions == null ? List.of() : dimensions);
    }
}
