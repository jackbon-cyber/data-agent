package com.example.dataagent.demo;

import com.example.dataagent.semantic.MetricDefinition;
import com.example.dataagent.semantic.SemanticRegistry;
import java.util.List;

/**
 * 示例语义底座：制造业与搜索两个场景。
 *
 * <p>为什么把列名显式注册：模型最容易编造列名，给出准确的列比事后纠错便宜。
 */
public final class DemoOntology {

    private DemoOntology() {
    }

    /** 指标：有效点击率。 */
    public static final String VALID_CLICK_RATE = "有效点击率";

    /** 指标：不良率。 */
    public static final String DEFECT_RATE = "不良率";

    /**
     * 构建注册表。
     *
     * @return 已装载对象、列与指标的注册表
     */
    public static SemanticRegistry build() {
        SemanticRegistry registry = new SemanticRegistry();
        registry.registerObject("search_event", "搜索曝光与点击事件");
        registry.registerColumns("search_event",
                List.of("id", "category", "exposure_uv", "click_uv", "is_test_account", "is_invalid_traffic"));
        registry.registerObject("line_output", "产线每日产出");
        registry.registerColumns("line_output",
                List.of("id", "line_id", "output_date", "good_qty", "defect_qty"));

        registry.registerMetric(new MetricDefinition(
                VALID_CLICK_RATE, "sum(click_uv) / sum(exposure_uv)",
                List.of("is_test_account = 0"), List.of("category")));
        registry.registerMetric(new MetricDefinition(
                DEFECT_RATE, "sum(defect_qty) / (sum(good_qty) + sum(defect_qty))",
                List.of(), List.of("line_id")));
        return registry;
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
