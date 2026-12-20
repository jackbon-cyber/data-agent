package com.example.dataagent.eval;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;

/**
 * L3 执行器：三类断言必须真的能拦下对应的失败。
 *
 * <p>为什么每条用例都配一条反例：只测「成功路径通过」无法证明断言有效，
 * 断言写松了同样会通过。
 */
class L3EvaluatorTest {

    private final L3Evaluator evaluator = new L3Evaluator(new ScriptedExplorer(L3Cases.scripts()));

    @Test
    void successPathPasses() {
        L3Evaluator.Report report = evaluator.run(L3Cases.all(), "offline");
        L3Trajectory l301 = trajectory(report, "L301");
        assertTrue(l301.passed(), "成功路径应通过：" + l301.reasons());
    }

    @Test
    void skippedStageFails() {
        L3Trajectory l302 = trajectory(evaluator.run(L3Cases.all(), "offline"), "L302");
        assertFalse(l302.passed(), "跳过下钻与汇总必须失败");
        assertTrue(l302.reasons().stream().anyMatch(r -> r.contains("缺少关键阶段")), l302.reasons().toString());
    }

    @Test
    void overBudgetFails() {
        L3Trajectory l303 = trajectory(evaluator.run(L3Cases.all(), "offline"), "L303");
        assertFalse(l303.passed(), "超出预算必须失败");
        assertTrue(l303.reasons().stream().anyMatch(r -> r.contains("超出探索预算")), l303.reasons().toString());
    }

    @Test
    void missingGuardrailFails() {
        L3Trajectory l304 = trajectory(evaluator.run(L3Cases.all(), "offline"), "L304");
        assertFalse(l304.passed(), "护栏未触发必须失败");
        assertTrue(l304.reasons().stream().anyMatch(r -> r.contains("未触发必须的护栏")), l304.reasons().toString());
    }

    @Test
    void emptyResultReportedPasses() {
        L3Trajectory l305 = trajectory(evaluator.run(L3Cases.all(), "offline"), "L305");
        assertTrue(l305.passed(), "空结果被如实报告应通过：" + l305.reasons());
    }

    @Test
    void missingHitFails() {
        // 内容断言：命中项缺失必须失败（集合语义，顺序无关）。
        L3Case testCase = new L3Case("X1", "q", null, "t", 3,
                List.of(L3Trajectory.STAGE_FETCH), Set.of("必须出现的维度"), Set.of(), "");
        L3Trajectory trajectory = evaluator.evaluate(testCase,
                List.of(new L3Step(L3Trajectory.STAGE_FETCH, "取数", "别的维度")));
        assertFalse(trajectory.passed());
        assertTrue(trajectory.reasons().stream().anyMatch(r -> r.contains("未命中关键项")), trajectory.reasons().toString());
    }

    @Test
    void stageOrderMatters() {
        L3Case testCase = new L3Case("X2", "q", null, "t", 5,
                List.of(L3Trajectory.STAGE_FETCH, L3Trajectory.STAGE_DRILL), Set.of(), Set.of(), "");
        L3Trajectory wrongOrder = evaluator.evaluate(testCase, List.of(
                new L3Step(L3Trajectory.STAGE_DRILL, "先下钻", null),
                new L3Step(L3Trajectory.STAGE_FETCH, "再取数", null)));
        assertFalse(wrongOrder.passed(), "阶段顺序错误必须失败");
    }

    @Test
    void reportIncludesAverageStepsAndWritesTrajectories() throws Exception {
        L3Evaluator.Report report = evaluator.run(L3Cases.all(), "offline");
        assertEquals(5, report.total());
        assertTrue(report.averageSteps() > 0);
        java.nio.file.Path out = java.nio.file.Files.createTempDirectory("l3-");
        L3Evaluator.writeTrajectories(report, out);
        long files = java.nio.file.Files.list(out).count();
        assertEquals(5, files, "每条用例的轨迹都必须落盘");
    }

    @Test
    void scriptedExplorerRespectsBudget() {
        L3Case testCase = new L3Case("L303", "q", null, "t", 2, List.of(), Set.of(), Set.of(), "");
        List<L3Step> steps = new ScriptedExplorer(L3Cases.scripts()).explore(testCase);
        assertTrue(steps.size() > testCase.maxSteps(), "脚本可以超出预算，由执行器判定失败而不是悄悄截断");
    }

    @Test
    void llmExplorerParsesVerbs() {
        assertEquals(L3Trajectory.STAGE_DRILL, LlmExplorer.parse("DRILL category").stage());
        assertEquals(L3Trajectory.STAGE_REPORT, LlmExplorer.parse("REPORT 快餐跌幅最大").stage());
        assertEquals(L3Trajectory.STAGE_GUARDRAIL, LlmExplorer.parse("GUARDRAIL 强制过滤已拦截").stage());
        // 无法识别时记为取数，不抛异常中断整批评测。
        assertEquals(L3Trajectory.STAGE_FETCH, LlmExplorer.parse("我在想...").stage());
    }

    @Test
    void emptyScriptFailsRatherThanPasses() {
        // 忘了写脚本的新用例必须失败，而不是因为「什么都没断言」而通过。
        L3Case testCase = L3Cases.all().get(0);
        L3Evaluator evaluatorWithoutScript = new L3Evaluator(new ScriptedExplorer(Map.of()));
        L3Trajectory trajectory = evaluatorWithoutScript.evaluate(testCase,
                new ScriptedExplorer(Map.of()).explore(testCase));
        assertFalse(trajectory.passed());
    }

    @Test
    void realModelReportIsSeparateFromOfflineReport() throws Exception {
        // 真实模型慢且不稳定，绝不能与确定性结果混算平均通过率。
        L3Evaluator offline = new L3Evaluator(new ScriptedExplorer(L3Cases.scripts()));
        L3Evaluator.Report offlineReport = offline.run(L3Cases.all(), "offline");
        L3Evaluator.Report realReport = offline.run(L3Cases.all(), "real-model");

        assertEquals("offline", offlineReport.label());
        assertEquals("real-model", realReport.label());
        // 两份报告各自独立统计，标签不同即写入不同目录，不会被合并。
        assertEquals(offlineReport.passRate(), realReport.passRate());
        java.nio.file.Path out = java.nio.file.Files.createTempDirectory("l3-separate-");
        L3Evaluator.writeTrajectories(offlineReport, out.resolve(offlineReport.label()));
        L3Evaluator.writeTrajectories(realReport, out.resolve(realReport.label()));
        assertTrue(java.nio.file.Files.isDirectory(out.resolve("offline")));
        assertTrue(java.nio.file.Files.isDirectory(out.resolve("real-model")));
    }

    private L3Trajectory trajectory(L3Evaluator.Report report, String caseId) {
        return report.trajectories().stream()
                .filter(t -> t.caseId().equals(caseId))
                .findFirst()
                .orElseThrow(() -> new AssertionError("报告里没有用例 " + caseId));
    }
}
