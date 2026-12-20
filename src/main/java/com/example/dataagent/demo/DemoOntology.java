package com.example.dataagent.demo;

import com.example.dataagent.semantic.MetricDefinition;
import com.example.dataagent.semantic.SemanticRegistry;
import java.util.List;

/**
 * 示例语义底座：制造业与搜索两个场景。
 *
 * <p>为什么把列名显式注册：模型最容易编造列名，给出准确的列比事后纠错便宜。
 *
 * <p>为什么可以指定租户：线上请求必须按自己的租户读取元数据，
 * 演示本体也必须能注册到某个具体租户下，否则真实租户一进来就什么都查不到。
 */
public final class DemoOntology {

    private DemoOntology() {
    }

    /** 指标：有效点击率。 */
    public static final String VALID_CLICK_RATE = "有效点击率";

    /** 指标：不良率。 */
    public static final String DEFECT_RATE = "不良率";

    /**
     * 把演示本体注册到默认租户。
     *
     * @return 已装载对象、列与指标的注册表
     */
    public static SemanticRegistry build() {
        return build(SemanticRegistry.DEFAULT_TENANT);
    }

    /**
     * 把演示本体注册到指定租户。
     *
     * @param tenant 租户
     * @return 注册表
     */
    public static SemanticRegistry build(String tenant) {
        SemanticRegistry registry = new SemanticRegistry();
        register(registry, tenant);
        return registry;
    }

    /**
     * 把一个租户的演示本体注册进已有的注册表。
     *
     * <p>用于多租户演示：每个租户都要有自己的元数据，
     * 而不是让所有租户共享默认租户的那一份。
     *
     * @param registry 注册表
     * @param tenant 租户
     */
    public static void register(SemanticRegistry registry, String tenant) {
        registry.registerObject(tenant, "search_event", "搜索曝光与点击事件");
        registry.registerColumns(tenant, "search_event",
                List.of("id", "category", "exposure_uv", "click_uv", "is_test_account", "is_invalid_traffic"));
        registry.registerObject(tenant, "line_output", "产线每日产出");
        registry.registerColumns(tenant, "line_output",
                List.of("id", "line_id", "output_date", "good_qty", "defect_qty"));

        registry.registerMetric(tenant, new MetricDefinition(
                VALID_CLICK_RATE, "sum(click_uv) / sum(exposure_uv)",
                List.of("is_test_account = 0"), List.of("category")));
        registry.registerMetric(tenant, new MetricDefinition(
                DEFECT_RATE, "sum(defect_qty) / (sum(good_qty) + sum(defect_qty))",
                List.of(), List.of("line_id")));
    }

    /**
     * 指标对应的主表。
     *
     * @param metric 指标名
     * @return 表名
     */
    public static String tableOf(String metric) {
        return DEFECT_RATE.equals(metric) ? "line_output" : "search_event";
    }
}
