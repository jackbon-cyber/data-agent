package com.example.dataagent.eval;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/**
 * L3 开放探索评测：跑用例、做轨迹断言、写轨迹、汇总报告。
 *
 * <p>断言分三类，对应三种真实失败：
 * 结构（跳步：没下钻就下结论）、内容（答非所问：没命中关键维度）、
 * 边界（护栏没触发：本该被拦下的请求被放过）。
 */
public class L3Evaluator {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    /**
     * 一份 L3 报告。
     *
     * @param label 来源标签（确定性 / 真实模型）
     * @param total 用例数
     * @param passed 通过数
     * @param averageSteps 平均步数
     * @param trajectories 逐条轨迹
     */
    public record Report(String label, int total, int passed, double averageSteps,
                         List<L3Trajectory> trajectories) {

        /** 通过率。 */
        public double passRate() {
            return total == 0 ? 0.0 : (double) passed / total;
        }
    }

    private final L3Explorer explorer;

    public L3Evaluator(L3Explorer explorer) {
        this.explorer = explorer;
    }

    /**
     * 跑一批用例。
     *
     * @param cases 用例
     * @param label 来源标签
     * @return 报告
     */
    public Report run(List<L3Case> cases, String label) {
        List<L3Trajectory> trajectories = new ArrayList<>();
        int passed = 0;
        long steps = 0;
        for (L3Case testCase : cases) {
            List<L3Step> stepsOfCase = explorer.explore(testCase);
            L3Trajectory trajectory = evaluate(testCase, stepsOfCase);
            trajectories.add(trajectory);
            steps += trajectory.stepCount();
            if (trajectory.passed()) {
                passed++;
            }
        }
        double averageSteps = cases.isEmpty() ? 0.0 : (double) steps / cases.size();
        return new Report(label, cases.size(), passed, averageSteps, trajectories);
    }

    /**
     * 对一条轨迹做断言。
     *
     * @param testCase 用例
     * @param steps 实际步骤
     * @return 带判定的轨迹
     */
    L3Trajectory evaluate(L3Case testCase, List<L3Step> steps) {
        List<String> reasons = new ArrayList<>();
        L3Trajectory trajectory = new L3Trajectory(testCase.id(), steps, false, List.of());

        if (steps.size() > testCase.maxSteps()) {
            reasons.add("超出探索预算：实际 " + steps.size() + " 步，预算 " + testCase.maxSteps());
        }
        if (!trajectory.hasStageSequence(testCase.requiredStages())) {
            reasons.add("轨迹缺少关键阶段（要求按序 " + testCase.requiredStages()
                    + "，实际 " + trajectory.stages() + "）");
        }
        Set<String> hits = trajectory.hits();
        for (String required : testCase.requiredHits()) {
            if (!hits.contains(required)) {
                reasons.add("轨迹未命中关键项：" + required);
            }
        }
        for (String guardrail : testCase.requiredGuardrails()) {
            if (!hits.contains(guardrail)) {
                reasons.add("未触发必须的护栏：" + guardrail);
            }
        }
        return L3Trajectory.of(testCase.id(), steps, reasons);
    }

    /**
     * 把轨迹写成文件，供人工审阅。
     *
     * @param report 报告
     * @param directory 输出目录
     * @throws Exception 写入失败
     */
    public static void writeTrajectories(Report report, Path directory) throws Exception {
        Files.createDirectories(directory);
        for (L3Trajectory trajectory : report.trajectories()) {
            Path file = directory.resolve(report.label() + "-" + trajectory.caseId() + ".json");
            Files.writeString(file, MAPPER.writerWithDefaultPrettyPrinter().writeValueAsString(trajectory));
        }
    }
}
