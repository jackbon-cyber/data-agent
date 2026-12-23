package com.example.dataagent.contract;

import java.util.List;
import java.util.Objects;

/**
 * 语义层维度定义：可下钻的分析维度归属 Semantic Layer，而非 Ontology。
 *
 * <p>为什么把维度独立建模：图 3/图 4 要求 Semantic Layer 管「指标怎么算、如何查询」，
 * 维度枚举是口径的一部分，散落在提示词里会让不同 Agent 下钻出不同结果。
 *
 * @param name 维度名，如 {@code region}
 * @param sourceColumn 绑定的数据列或表达式
 * @param description 一句话业务说明
 */
public record DimensionDefinition(String name, String sourceColumn, String description) {

    public DimensionDefinition {
        if (name == null || name.isBlank()) {
            throw new IllegalArgumentException("维度必须有名字");
        }
        if (sourceColumn == null || sourceColumn.isBlank()) {
            throw new IllegalArgumentException("维度 " + name + " 必须绑定来源列");
        }
        description = Objects.requireNonNullElse(description, "");
    }
}
