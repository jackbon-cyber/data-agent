package com.example.dataagent.generate;

import com.example.dataagent.semantic.MetricDefinition;
import java.util.ArrayList;
import java.util.List;

/**
 * 模板化的 SQL 生成器（示例用的确定性实现）。
 *
 * <p>为什么把强制过滤拼进 WHERE：口径里的过滤不是建议，是定义的一部分。
 * 漏掉它 SQL 依然能跑，只是答案是错的，这正是最危险的失败。
 */
public class TemplateSqlGenerator implements SqlGenerator {

    @Override
    public String generate(QueryIntent intent, MetricDefinition metric) {
        StringBuilder sql = new StringBuilder("select ");
        if (intent.dimension() != null && !intent.dimension().isBlank()) {
            sql.append(intent.dimension()).append(" as dimension, ");
        }
        sql.append(metric != null ? metric.expression() : "*");
        sql.append(" from ").append(intent.table());

        List<String> conditions = new ArrayList<>();
        if (metric != null) {
            conditions.addAll(metric.requiredFilters());
        }
        conditions.addAll(intent.filters());

        if (!conditions.isEmpty()) {
            sql.append(" where ").append(String.join(" and ", conditions));
        }
        if (intent.dimension() != null && !intent.dimension().isBlank()) {
            sql.append(" group by ").append(intent.dimension());
        }
        return sql.toString();
    }
}
