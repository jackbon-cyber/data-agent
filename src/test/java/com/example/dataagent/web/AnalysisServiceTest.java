package com.example.dataagent.web;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.example.dataagent.demo.DemoData;
import com.example.dataagent.generate.GeneratorAgent;
import com.example.dataagent.generate.QueryExecutor;
import com.example.dataagent.semantic.MetricDefinition;
import com.example.dataagent.semantic.SemanticRegistry;
import com.example.dataagent.verify.AssertionType;
import com.example.dataagent.verify.ReviewOpinion;
import com.example.dataagent.verify.StructuredConclusion;
import com.example.dataagent.verify.Verdict;
import java.math.BigDecimal;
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

    @Test
    void reviewWithOnlyTextIsPartialAndSaysWhatIsMissing() {
        // 复核只给了文本：不得用草稿的数值补齐它，只能判部分通过。
        AnalysisService service = service();
        service.useReviewer(input -> new ReviewOpinion(
                Verdict.PASSED, "看起来没问题", List.of("数据可复算"), "可进入报告"));

        AnalysisResponse response = service.analyze(
                "有效点击率为什么下降", "有效点击率", "search_event", "category", List.of());

        assertEquals("PARTIAL", response.verdict());
        assertFalse(response.trusted());
        assertTrue(response.reviewReasons().stream().anyMatch(r -> r.contains("结构化")),
                String.valueOf(response.reviewReasons()));
    }

    @Test
    void reviewMissingADraftValueIsPartial() {
        // 复核核对了 rate 但没核对 count：草稿多出的数值必须被判出来。
        AnalysisService service = service();
        service.useReviewer(input -> new ReviewOpinion(
                Verdict.PASSED, "复核结论", List.of("数据可复算"), "可进入报告",
                new StructuredConclusion("有效点击率",
                        java.util.Map.of("click_uv", new BigDecimal("10")),
                        java.util.Map.of(), AssertionType.EQUALS, "复核结论")));

        AnalysisResponse response = service.analyze(
                "有效点击率为什么下降", "有效点击率", "search_event", "category", List.of());

        assertEquals("PARTIAL", response.verdict());
        assertFalse(response.trusted());
        assertTrue(response.reviewReasons().stream().anyMatch(r -> r.contains("复核没有核对")),
                String.valueOf(response.reviewReasons()));
    }

    @Test
    void reviewMatchingDraftIsTrusted() {
        AnalysisService service = service();
        // 复核者用同一份结果独立复算，得到与草稿一致的结构化结论。
        service.useReviewer(input -> {
            StructuredConclusion independent =
                    GeneratorAgent.conclude("有效点击率", input.result());
            return new ReviewOpinion(
                    Verdict.PASSED, independent.displayText(), List.of("数据可复算"), "可进入报告", independent);
        });

        AnalysisResponse response = service.analyze(
                "有效点击率为什么下降", "有效点击率", "search_event", "category", List.of());

        assertEquals("PASSED", response.verdict());
        assertTrue(response.trusted());
    }
}
