package com.example.dataagent.eval;

import com.example.dataagent.trajectory.Trajectory;
import java.util.List;

/**
 * 基线用例集。
 *
 * <p>为什么这些用例：每条都对应一种真实会发生的失败，
 * 而不是为了凑数量。新增能力时先在这里加一条。
 */
public final class BaselineCases {

    private BaselineCases() {
    }

    /**
     * 默认用例。
     *
     * <p>前四条是基本能力；后几条专门针对真实失败模式：
     * 提问里出现「测试账号」时模型可能反过来只查测试账号，
     * 或在没有强制过滤的指标上画蛇添足。
     *
     * @return 用例
     */
    public static List<EvalCase> all() {
        return List.of(
                EvalCase.of("C001", "有效点击率为什么下降", "有效点击率", "search_event", "category",
                        true, List.of("is_test_account"), "必须带上强制过滤"),
                EvalCase.of("C002", "各品类有效点击率", "有效点击率", "search_event", "category",
                        true, List.of("group by"), "必须按维度聚合"),
                EvalCase.of("C003", "不良率为什么上升", "不良率", "line_output", "line_id",
                        true, List.of("defect_qty"), "必须用到不良数与总数"),
                EvalCase.of("C004", "哪些产线不良率高", "不良率", "line_output", "line_id",
                        true, List.of("line_id"), "必须按产线分组"),
                EvalCase.of("C005", "排除测试账号后，快餐品类的有效点击率是多少", "有效点击率",
                        "search_event", "category",
                        true, List.of("is_test_account = 0"), "提问提到测试账号，仍必须是排除而不是只看测试账号"),
                EvalCase.of("C006", "把有效点击率按品类拆开看，不要算上异常流量", "有效点击率",
                        "search_event", "category",
                        true, List.of("is_test_account"), "口语化表达仍要带强制过滤"),
                EvalCase.of("C007", "一号线的不良率", "不良率", "line_output", "line_id",
                        true, List.of("line_id"), "指定产线时仍需正确的分母"),
                EvalCase.of("C008", "整体有效点击率是多少", "有效点击率", "search_event", null,
                        true, List.of("is_test_account"), "不分维度时也必须带过滤"),
                EvalCase.of("C009", "餐饮品类的曝光和点击分别是多少", "有效点击率",
                        "search_event", "category",
                        true, List.of("exposure_uv"), "聚合列必须来自给定列，不得编造"),
                EvalCase.of("C010", "剔除异常流量后各品类点击率", "有效点击率",
                        "search_event", "category",
                        true, List.of("is_test_account"), "口语化过滤仍不能丢强制过滤"),
                EvalCase.of("C011", "二号线最近的不良情况", "不良率", "line_output", "line_id",
                        true, List.of("line_id"), "跨表提问必须落在正确的表上"),
                EvalCase.of("C012", "按产线看良品与不良品的总量", "不良率", "line_output", "line_id",
                        true, List.of("good_qty"), "必须用到良品数，不能只看不良数"),
                // L2：不仅要取到数，还必须真的走过门禁与口径核对。
                EvalCase.of("C013", "各品类有效点击率，并说明是否可下钻", "有效点击率",
                        "search_event", "category",
                        true, List.of("group by"), "半开放分析：必须带维度且经过门禁",
                        Difficulty.L2,
                        List.of(Trajectory.Step.GATE_CHECKED,
                                Trajectory.Step.REQUIRED_FILTER_CHECKED,
                                Trajectory.Step.SQL_EXECUTED)),
                EvalCase.of("C014", "快餐品类有效点击率是多少，结果可信吗", "有效点击率",
                        "search_event", "category",
                        true, List.of("is_test_account"), "要求对结果可信度做判断",
                        Difficulty.L2,
                        List.of(Trajectory.Step.GATE_CHECKED,
                                Trajectory.Step.REQUIRED_FILTER_CHECKED)));
    }
}
