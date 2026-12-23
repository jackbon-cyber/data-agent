package com.example.dataagent.contract;

import java.util.List;
import java.util.Objects;

/**
 * Semantic Layer 指标定义：唯一权威口径，含表达式、维度、强制过滤与口径版本。
 *
 * <p>为什么要有口径版本：口径变更必须可追溯，否则历史分析结论无法解释差异。
 * 为什么强制过滤是一等字段：SQL 语法正确而业务口径错误，比查询报错更危险。
 *
 * @param name 指标标识
 * @param expression 计算表达式
 * @param requiredFilters 必须出现在 SQL 语法树中的过滤条件
 * @param dimensions 可下钻维度名集合
 * @param version 口径版本，形如 {@code 1}
 */
public record MetricContract(
        String name,
        String expression,
        List<String> requiredFilters,
        List<String> dimensions,
        String version) {

    public static final String DEFAULT_VERSION = "1";

    public MetricContract {
        if (name == null || name.isBlank()) {
            throw new IllegalArgumentException("指标必须有名字");
        }
        if (expression == null || expression.isBlank()) {
            throw new IllegalArgumentException("指标 " + name + " 必须有表达式");
        }
        requiredFilters = List.copyOf(requiredFilters == null ? List.of() : requiredFilters);
        dimensions = List.copyOf(dimensions == null ? List.of() : dimensions);
        version = version == null || version.isBlank() ? DEFAULT_VERSION : version;
        Objects.requireNonNull(version);
    }

    /**
     * 从旧版轻量指标口径转换为统一契约，保持向后兼容。
     *
     * @param legacy 既有指标定义
     * @return 等价的统一契约
     */
    public static MetricContract from(com.example.dataagent.semantic.MetricDefinition legacy) {
        if (legacy == null) {
            throw new IllegalArgumentException("指标定义不能为空");
        }
        return new MetricContract(legacy.name(), legacy.expression(),
                legacy.requiredFilters(), legacy.dimensions(), DEFAULT_VERSION);
    }

    /**
     * 转换为旧版轻量口径，供既有调用方继续使用。
     *
     * @return 等价的旧版指标定义
     */
    public com.example.dataagent.semantic.MetricDefinition toLegacy() {
        return new com.example.dataagent.semantic.MetricDefinition(
                name, expression, requiredFilters, dimensions);
    }
}
