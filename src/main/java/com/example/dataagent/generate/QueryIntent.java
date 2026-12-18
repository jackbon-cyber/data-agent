package com.example.dataagent.generate;

import java.util.List;

/**
 * 从自然语言问题解析出的查询意图。
 *
 * @param metric 指标名，可为空
 * @param table 主表名
 * @param dimension 分组维度，可为空
 * @param filters 额外过滤条件
 */
public record QueryIntent(
        String metric,
        String table,
        String dimension,
        List<String> filters) {

    public QueryIntent {
        filters = List.copyOf(filters == null ? List.of() : filters);
    }
}
