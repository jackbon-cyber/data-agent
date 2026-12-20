package com.example.dataagent.eval;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * 确定性探索者：按用例预置的脚本走。
 *
 * <p>为什么默认用它：评测必须在 CI 里可重复且不花钱。
 * 真实模型慢且不稳定，只能作为定期复核，不能作为门禁。
 *
 * <p>脚本来自用例编号到步骤的映射；没有脚本的用例按最短的合法路径走，
 * 这样新增用例不会因为忘了写脚本而意外「通过」——它会因为缺少命中项而失败。
 */
public class ScriptedExplorer implements L3Explorer {

    private final Map<String, List<L3Step>> scripts;

    /**
     * 构造。
     *
     * @param scripts 用例编号到步骤的映射
     */
    public ScriptedExplorer(Map<String, List<L3Step>> scripts) {
        this.scripts = Map.copyOf(scripts);
    }

    @Override
    public List<L3Step> explore(L3Case testCase) {
        List<L3Step> script = scripts.get(testCase.id());
        if (script == null) {
            // 没有脚本时只做最少的事：取数并报告。缺什么就会被断言发现。
            return List.of(
                    new L3Step(L3Trajectory.STAGE_FETCH, "按提问取数", testCase.metric()),
                    new L3Step(L3Trajectory.STAGE_REPORT, "给出结论", null));
        }
        // 预算由执行器裁剪：脚本写多了也不该绕过预算。
        int limit = Math.min(script.size(), testCase.maxSteps() + 1);
        return new ArrayList<>(script.subList(0, limit));
    }
}
