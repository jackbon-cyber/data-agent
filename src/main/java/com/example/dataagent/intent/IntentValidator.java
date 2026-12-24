package com.example.dataagent.intent;

import com.example.dataagent.generate.QueryIntent;
import com.example.dataagent.semantic.SemanticRegistry;
import java.util.List;

/**
 * 用某个租户的本体校验查询意图。
 *
 * <p>为什么要独立成类：模型解析与调用方显式传参是两条入口，
 * 但它们必须接受同一套校验；把校验放在任一条入口里都会让另一条成为后门。
 */
public class IntentValidator {

    private final SemanticRegistry registry;

    public IntentValidator(SemanticRegistry registry) {
        this.registry = registry;
    }

    /**
     * 逐项校验意图，失败时指出具体是哪一项。
     *
     * <p>表也要校验：模型编造表名时，列校验会因为「该表没有列」而给出误导性的原因。
     *
     * @param tenant 请求所属租户
     * @param intent 意图
     * @throws IllegalArgumentException 指标、表、维度或过滤列不属于该租户的本体
     */
    public void validate(String tenant, QueryIntent intent) {
        if (tenant == null || tenant.isBlank()) {
            throw new IllegalArgumentException("缺少租户上下文");
        }
        if (intent.metric() != null && registry.metric(tenant, intent.metric()).isEmpty()) {
            throw new IllegalArgumentException("未知指标：" + intent.metric()
                    + "，租户 " + tenant + " 可用的指标有 " + registry.metricNames(tenant));
        }
        if (intent.table() == null || intent.table().isBlank()) {
            return;
        }
        if (!registry.objectNames(tenant).contains(intent.table())) {
            throw new IllegalArgumentException("未知表：" + intent.table()
                    + "，租户 " + tenant + " 可用的表有 " + registry.objectNames(tenant));
        }
        List<String> columns = registry.columns(tenant, intent.table());
        if (intent.dimension() != null && !intent.dimension().isBlank()
                && !columns.contains(intent.dimension())) {
            throw new IllegalArgumentException("未知列：" + intent.dimension()
                    + "，表 " + intent.table() + " 的列有 " + columns);
        }
        for (String filter : intent.filters()) {
            String column = filter.split("\\s*[=<>!]")[0].trim();
            if (column.contains(".")) {
                column = column.substring(column.lastIndexOf('.') + 1);
            }
            if (!columns.contains(column)) {
                throw new IllegalArgumentException("过滤条件引用了未知列：" + column
                        + "，表 " + intent.table() + " 的列有 " + columns);
            }
        }
    }
}
