package com.example.dataagent.generate;

import java.util.List;

/**
 * 从自然语言问题解析出的查询意图。
 *
 * @param metric 指标名，可为空
 * @param table 主表名
 * @param dimension 分组维度，可为空
 * @param filters 额外过滤条件
 * @param availableColumns 该表可用的列，供模型参考，避免编造列名
 */
public record QueryIntent(
        String metric,
        String table,
        String dimension,
        List<String> filters,
        List<String> availableColumns) {

    public QueryIntent {
        filters = List.copyOf(filters == null ? List.of() : filters);
        availableColumns = List.copyOf(availableColumns == null ? List.of() : availableColumns);
    }

    /** 不带列信息的简写。 */
    public QueryIntent(String metric, String table, String dimension, List<String> filters) {
        this(metric, table, dimension, filters, List.of());
    }
}
