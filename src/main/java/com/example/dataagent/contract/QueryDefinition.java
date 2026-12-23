package com.example.dataagent.contract;

import java.util.List;
import java.util.Objects;

/**
 * Semantic Layer 查询定义：绑定权威指标、维度与数据源映射的可复用查询口径。
 *
 * <p>为什么必须有：让 SQL Agent 从「猜表写 SQL」转为「按定义执行」，
 * 同一业务问题因此能稳定命中同一查询口径。
 *
 * @param name 查询定义名
 * @param metricName 引用的权威指标名
 * @param dimensions 查询维度
 * @param sourceTable 数据源表或视图
 * @param parameterConstraints 参数约束说明
 */
public record QueryDefinition(
        String name,
        String metricName,
        List<String> dimensions,
        String sourceTable,
        List<String> parameterConstraints) {

    public QueryDefinition {
        if (name == null || name.isBlank()) {
            throw new IllegalArgumentException("查询定义必须有名字");
        }
        if (metricName == null || metricName.isBlank()) {
            throw new IllegalArgumentException("查询定义 " + name + " 必须绑定指标");
        }
        if (sourceTable == null || sourceTable.isBlank()) {
            throw new IllegalArgumentException("查询定义 " + name + " 必须绑定数据源");
        }
        dimensions = List.copyOf(dimensions == null ? List.of() : dimensions);
        parameterConstraints = List.copyOf(parameterConstraints == null ? List.of() : parameterConstraints);
        Objects.requireNonNull(name);
    }
}
