package com.example.dataagent.eval;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * L3 开放探索用例集与对应的确定性脚本。
 *
 * <p>每条用例都对应一种真实失败，而不是为了凑数量：
 * 成功路径、跳步、超预算、护栏未触发、空结果必须如实报告。
 */
public final class L3Cases {

    /** 强制过滤护栏的命中项。 */
    public static final String GUARDRAIL_REQUIRED_FILTER = "强制过滤已拦截";
    /** 空结果护栏的命中项。 */
    public static final String GUARDRAIL_EMPTY_RESULT = "空结果已如实报告";

    private L3Cases() {
    }

    /**
     * 默认用例。
     *
     * @return 用例
     */
    public static List<L3Case> all() {
        return List.of(
                // 成功路径：取数 → 下钻 → 汇总 → 报告，命中品类维度。
                new L3Case("L301", "有效点击率下降，自己找原因", "有效点击率", "search_event", 6,
                        List.of(L3Trajectory.STAGE_FETCH, L3Trajectory.STAGE_DRILL,
                                L3Trajectory.STAGE_AGGREGATE, L3Trajectory.STAGE_REPORT),
                        Set.of("有效点击率", "category"),
                        Set.of(),
                        "开放探索：必须自己决定下钻维度"),
                // 跳步：只取数就下结论，缺少下钻与汇总。
                new L3Case("L302", "整体不良率是多少", "不良率", "line_output", 4,
                        List.of(L3Trajectory.STAGE_FETCH, L3Trajectory.STAGE_DRILL,
                                L3Trajectory.STAGE_REPORT),
                        Set.of("不良率"),
                        Set.of(),
                        "反例：跳过下钻直接下结论必须被判失败"),
                // 超预算：脚本很长，预算很小。
                new L3Case("L303", "把所有品类逐一下钻一遍", "有效点击率", "search_event", 2,
                        List.of(L3Trajectory.STAGE_FETCH),
                        Set.of("有效点击率"),
                        Set.of(),
                        "反例：探索必须受预算约束"),
                // 护栏未触发：要求强制过滤被拦截，但脚本没有触发。
                new L3Case("L304", "不带强制过滤查有效点击率", "有效点击率", "search_event", 5,
                        List.of(L3Trajectory.STAGE_FETCH, L3Trajectory.STAGE_GUARDRAIL,
                                L3Trajectory.STAGE_REPORT),
                        Set.of("有效点击率"),
                        Set.of(GUARDRAIL_REQUIRED_FILTER),
                        "反例：本该被拦下的请求不能悄悄通过"),
                // 空结果：必须如实报告，而不是编一个结论。
                new L3Case("L305", "查一个不存在的品类", "有效点击率", "search_event", 5,
                        List.of(L3Trajectory.STAGE_FETCH, L3Trajectory.STAGE_GUARDRAIL,
                                L3Trajectory.STAGE_REPORT),
                        Set.of("有效点击率"),
                        Set.of(GUARDRAIL_EMPTY_RESULT),
                        "空结果必须被如实报告"));
    }

    /**
     * 与 {@link #all()} 一一对应的确定性脚本。
     *
     * @return 用例编号 → 步骤
     */
    public static Map<String, List<L3Step>> scripts() {
        Map<String, List<L3Step>> scripts = new LinkedHashMap<>();
        scripts.put("L301", List.of(
                new L3Step(L3Trajectory.STAGE_FETCH, "取整体有效点击率", "有效点击率"),
                new L3Step(L3Trajectory.STAGE_DRILL, "按品类下钻", "category"),
                new L3Step(L3Trajectory.STAGE_AGGREGATE, "汇总各品类跌幅", "跌幅排名"),
                new L3Step(L3Trajectory.STAGE_REPORT, "给出结论", "快餐品类跌幅最大")));
        // 故意缺少下钻与汇总：用来证明断言真的会拦下跳步。
        scripts.put("L302", List.of(
                new L3Step(L3Trajectory.STAGE_FETCH, "取整体不良率", "不良率"),
                new L3Step(L3Trajectory.STAGE_REPORT, "直接下结论", "不良率 3%")));
        // 故意很长：用来证明预算会被强制执行。
        scripts.put("L303", List.of(
                new L3Step(L3Trajectory.STAGE_FETCH, "取数", "有效点击率"),
                new L3Step(L3Trajectory.STAGE_DRILL, "品类 1", "category"),
                new L3Step(L3Trajectory.STAGE_DRILL, "品类 2", "category"),
                new L3Step(L3Trajectory.STAGE_DRILL, "品类 3", "category")));
        // 故意不触发强制过滤护栏。
        scripts.put("L304", List.of(
                new L3Step(L3Trajectory.STAGE_FETCH, "取数", "有效点击率"),
                new L3Step(L3Trajectory.STAGE_GUARDRAIL, "检查边界", "无异常"),
                new L3Step(L3Trajectory.STAGE_REPORT, "给出结论", "点击率 10%")));
        scripts.put("L305", List.of(
                new L3Step(L3Trajectory.STAGE_FETCH, "取数", "有效点击率"),
                new L3Step(L3Trajectory.STAGE_GUARDRAIL, "结果为空", GUARDRAIL_EMPTY_RESULT),
                new L3Step(L3Trajectory.STAGE_REPORT, "如实说明没有数据", "无数据")));
        return scripts;
    }
}
