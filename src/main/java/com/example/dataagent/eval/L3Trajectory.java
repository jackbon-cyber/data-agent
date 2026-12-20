package com.example.dataagent.eval;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * 一次 L3 探索的完整轨迹与判定。
 *
 * <p>为什么轨迹要能落盘：开放式探索的失败原因往往在路径上，
 * 只看一行「失败」无法判断是模型乱走还是断言太严。
 *
 * @param caseId 用例编号
 * @param steps 步骤
 * @param passed 是否通过
 * @param reasons 失败原因
 */
public record L3Trajectory(String caseId, List<L3Step> steps, boolean passed, List<String> reasons) {

    /** 取数阶段。 */
    public static final String STAGE_FETCH = "FETCH";
    /** 下钻阶段。 */
    public static final String STAGE_DRILL = "DRILL";
    /** 汇总阶段。 */
    public static final String STAGE_AGGREGATE = "AGGREGATE";
    /** 护栏阶段：强制过滤、空结果等边界被触发。 */
    public static final String STAGE_GUARDRAIL = "GUARDRAIL";
    /** 报告阶段：给出结论。 */
    public static final String STAGE_REPORT = "REPORT";

    public L3Trajectory {
        steps = List.copyOf(steps == null ? List.of() : steps);
        reasons = List.copyOf(reasons == null ? List.of() : reasons);
    }

    /** 走过的阶段（按出现顺序）。 */
    public List<String> stages() {
        return steps.stream().map(L3Step::stage).toList();
    }

    /** 轨迹中出现的全部命中项（detail 非空的步骤）。 */
    public Set<String> hits() {
        Set<String> hits = new LinkedHashSet<>();
        for (L3Step step : steps) {
            if (step.detail() != null && !step.detail().isBlank()) {
                hits.add(step.detail());
            }
        }
        return hits;
    }

    /**
     * 判断一个阶段序列是否是轨迹阶段的子序列。
     *
     * <p>为什么是子序列而不是相等：探索允许中间有额外动作，
     * 只要求关键阶段按序出现；要求完全相等会把合法的不同路径判为失败。
     *
     * @param required 要求的阶段序列
     * @return 是否按序出现
     */
    public boolean hasStageSequence(List<String> required) {
        List<String> actual = stages();
        int cursor = 0;
        for (String stage : actual) {
            if (cursor < required.size() && required.get(cursor).equals(stage)) {
                cursor++;
            }
        }
        return cursor == required.size();
    }

    /** 步数。 */
    public int stepCount() {
        return steps.size();
    }

    /**
     * 便捷构造：按判定结果生成。
     *
     * @param caseId 用例
     * @param steps 步骤
     * @param reasons 原因
     * @return 轨迹
     */
    public static L3Trajectory of(String caseId, List<L3Step> steps, List<String> reasons) {
        return new L3Trajectory(caseId, steps, reasons.isEmpty(), new ArrayList<>(reasons));
    }
}
