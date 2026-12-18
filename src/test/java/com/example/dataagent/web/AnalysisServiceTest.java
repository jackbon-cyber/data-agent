package com.example.dataagent.web;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.example.dataagent.demo.DemoData;
import com.example.dataagent.generate.QueryExecutor;
import com.example.dataagent.semantic.MetricDefinition;
import com.example.dataagent.semantic.SemanticRegistry;
import java.util.List;
import org.junit.jupiter.api.Test;

class AnalysisServiceTest {

    private AnalysisService service() {
        SemanticRegistry registry = new SemanticRegistry();
        registry.registerObject("search_event", "搜索事件");
        registry.registerMetric(new MetricDefinition(
                "有效点击率", "sum(click_uv) / sum(exposure_uv)",
                List.of("is_test_account = 0"), List.of("category")));
        return new AnalysisService(registry, new QueryExecutor(DemoData.create()));
    }

    @Test
    void trustedOnlyWhenGateAndReviewAgree() {
        AnalysisResponse response = service().analyze(
                "有效点击率为什么下降", "有效点击率", "search_event", "category", List.of());
        assertTrue(response.gatePassed());
        assertEquals("PASSED", response.verdict());
        assertTrue(response.trusted());
        assertTrue(response.rows().size() > 0);
    }

    @Test
    void executionFailureIsNotTrusted() {
        // 维度在表里不存在：执行失败必须体现为不可信。
        AnalysisResponse response = service().analyze(
                "有效点击率", "有效点击率", "search_event", "不存在的列", List.of());
        assertFalse(response.gatePassed());
        assertFalse(response.trusted());
        assertEquals("FAILED", response.verdict());
        assertTrue(response.gateIssues().contains("EXECUTION_FAILED"));
    }

    @Test
    void unknownMetricIsRejected() {
        assertThrows(IllegalArgumentException.class, () -> service().analyze(
                "x", "不存在的指标", "search_event", null, List.of()));
    }
}
