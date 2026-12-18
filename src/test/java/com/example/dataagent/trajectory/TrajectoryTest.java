package com.example.dataagent.trajectory;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.example.dataagent.demo.DemoData;
import com.example.dataagent.demo.DemoOntology;
import com.example.dataagent.generate.QueryExecutor;
import com.example.dataagent.semantic.SemanticRegistry;
import com.example.dataagent.verify.IndependentReviewer;
import com.example.dataagent.web.AnalysisResponse;
import com.example.dataagent.web.AnalysisService;
import java.util.List;
import org.junit.jupiter.api.Test;

class TrajectoryTest {

    private AnalysisService service() {
        SemanticRegistry registry = DemoOntology.build();
        QueryExecutor executor = new QueryExecutor(DemoData.create());
        return new AnalysisService(registry, executor, new IndependentReviewer(executor));
    }

    @Test
    void containsReportsPresence() {
        Trajectory trajectory = new Trajectory(List.of(
                Trajectory.Step.INTENT_RESOLVED, Trajectory.Step.SQL_EXECUTED));
        assertTrue(trajectory.contains(Trajectory.Step.SQL_EXECUTED));
        assertFalse(trajectory.contains(Trajectory.Step.BLIND_REVIEWED));
    }

    @Test
    void missingListsAbsentSteps() {
        Trajectory trajectory = new Trajectory(List.of(Trajectory.Step.INTENT_RESOLVED));
        assertEquals(List.of(Trajectory.Step.GATE_CHECKED),
                trajectory.missing(List.of(Trajectory.Step.INTENT_RESOLVED, Trajectory.Step.GATE_CHECKED)));
    }

    @Test
    void successfulAnalysisRecordsFullTrajectory() {
        // 轨迹必须能证明「门禁和复核真的跑过」，而不只是最终数字对。
        AnalysisResponse response = service().analyze(
                "有效点击率为什么下降", "有效点击率", "search_event", "category", List.of());
        List<String> steps = response.trajectory();
        assertTrue(steps.contains(Trajectory.Step.GATE_CHECKED.name()), steps.toString());
        assertTrue(steps.contains(Trajectory.Step.REQUIRED_FILTER_CHECKED.name()), steps.toString());
        assertTrue(steps.contains(Trajectory.Step.BLIND_REVIEWED.name()), steps.toString());
        assertTrue(steps.contains(Trajectory.Step.SQL_EXECUTED.name()), steps.toString());
    }

    @Test
    void failedExecutionDoesNotClaimExecutionStep() {
        // 执行失败却记录「已执行」，就是在轨迹上说谎。
        AnalysisResponse response = service().analyze(
                "有效点击率", "有效点击率", "search_event", "不存在的列", List.of());
        assertFalse(response.trajectory().contains(Trajectory.Step.SQL_EXECUTED.name()));
        assertTrue(response.trajectory().contains(Trajectory.Step.SQL_GENERATED.name()));
    }

    @Test
    void metricWithoutFiltersSkipsFilterStep() {
        // 没有强制过滤的指标不该出现「已核对过滤」。
        AnalysisResponse response = service().analyze(
                "不良率为什么上升", "不良率", "line_output", "line_id", List.of());
        assertFalse(response.trajectory().contains(Trajectory.Step.REQUIRED_FILTER_CHECKED.name()));
    }
}
