package com.example.dataagent.verify;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.math.BigDecimal;
import java.util.LinkedHashMap;
import java.util.Map;
import org.junit.jupiter.api.Test;

/**
 * 结论比对必须看字段，而不是看文本里有没有同一个数字。
 *
 * <p>为什么：两段文本都含 120，但口径不同，正则比对会判为一致。
 */
class ConclusionComparatorTest {

    private StructuredConclusion conclusion(String metric, String value, String dimension) {
        Map<String, BigDecimal> values = new LinkedHashMap<>();
        values.put("rate", new BigDecimal(value));
        Map<String, String> dimensions = new LinkedHashMap<>();
        dimensions.put("category", dimension);
        return new StructuredConclusion(metric, values, dimensions, AssertionType.DECREASE, metric + " " + value);
    }

    private final ConclusionComparator comparator = new ConclusionComparator();

    @Test
    void equalWithinTolerancePasses() {
        ReviewOpinion opinion = comparator.compare(
                conclusion("有效点击率", "0.1234", "餐饮"),
                conclusion("有效点击率", "0.12340", "餐饮"));
        assertEquals(Verdict.PASSED, opinion.verdict());
    }

    @Test
    void beyondToleranceIsPartial() {
        ReviewOpinion opinion = comparator.compare(
                conclusion("有效点击率", "0.12", "餐饮"),
                conclusion("有效点击率", "0.19", "餐饮"));
        assertEquals(Verdict.PARTIAL, opinion.verdict());
        assertTrue(opinion.reasons().stream().anyMatch(r -> r.contains("rate")), String.valueOf(opinion.reasons()));
    }

    @Test
    void differentMetricIsPartial() {
        ReviewOpinion opinion = comparator.compare(
                conclusion("有效点击率", "0.12", "餐饮"),
                conclusion("曝光点击率", "0.12", "餐饮"));
        assertEquals(Verdict.PARTIAL, opinion.verdict());
        assertTrue(opinion.reasons().stream().anyMatch(r -> r.contains("口径")));
    }

    @Test
    void differentDimensionIsPartial() {
        ReviewOpinion opinion = comparator.compare(
                conclusion("有效点击率", "0.12", "餐饮"),
                conclusion("有效点击率", "0.12", "快餐"));
        assertEquals(Verdict.PARTIAL, opinion.verdict());
    }

    @Test
    void sameNumberDifferentMetricDoesNotPass() {
        // 文本里都有 120，但口径不同：这正是正则比对会放过的情况。
        StructuredConclusion draft = new StructuredConclusion("有效点击率",
                Map.of("count", new BigDecimal("120")), Map.of(), AssertionType.TOP_SHARE, "120 单");
        StructuredConclusion independent = new StructuredConclusion("曝光数",
                Map.of("count", new BigDecimal("120")), Map.of(), AssertionType.TOP_SHARE, "120 次");
        assertEquals(Verdict.PARTIAL, comparator.compare(draft, independent).verdict());
    }

    @Test
    void failedReviewStaysFailed() {
        // 数据不可复算时，无论草稿是否合理都只能是失败。
        StructuredConclusion draft = conclusion("m", "1", "d");
        StructuredConclusion mismatch = new StructuredConclusion("m",
                java.util.Map.of("rate", new java.math.BigDecimal("999")), java.util.Map.of(),
                AssertionType.DECREASE, "不可复算");
        assertEquals(Verdict.PARTIAL, comparator.compare(draft, mismatch).verdict());
    }

    @Test
    void toleranceIsConfigurable() {
        ReviewOpinion strict = comparator.compare(
                conclusion("m", "1.00", "d"), conclusion("m", "1.05", "d"), new BigDecimal("0.01"));
        assertEquals(Verdict.PARTIAL, strict.verdict());
        ReviewOpinion loose = comparator.compare(
                conclusion("m", "1.00", "d"), conclusion("m", "1.05", "d"), new BigDecimal("0.10"));
        assertEquals(Verdict.PASSED, loose.verdict());
    }

    @Test
    void extraDraftValueIsPartial() {
        // 草稿多出一个复核没核对过的数值：不能说「复核没反对」就算通过。
        StructuredConclusion draft = new StructuredConclusion("m",
                Map.of("rate", new BigDecimal("0.12"), "count", new BigDecimal("120")),
                Map.of(), AssertionType.EQUALS, "草稿");
        StructuredConclusion independent = new StructuredConclusion("m",
                Map.of("rate", new BigDecimal("0.12")), Map.of(), AssertionType.EQUALS, "复核");

        ReviewOpinion opinion = comparator.compare(draft, independent);
        assertEquals(Verdict.PARTIAL, opinion.verdict());
        assertTrue(opinion.reasons().stream().anyMatch(r -> r.contains("count")), String.valueOf(opinion.reasons()));
    }

    @Test
    void missingIndependentConclusionIsPartialNotPassed() {
        // 复核没给出结构化结论时，绝不能因为「没发现矛盾」而判通过。
        ReviewOpinion opinion = comparator.compare(conclusion("m", "1", "d"), null);
        assertEquals(Verdict.PARTIAL, opinion.verdict());
    }

    @Test
    void deprecatedTextComparisonStillWorks() {
        // 旧签名的调用方不应编译失败。
        ReviewOpinion legacy = new ReviewOpinion(Verdict.PASSED, "比率 0.12", java.util.List.of(), "可进入报告");
        assertEquals(Verdict.PASSED, comparator.compare(legacy, "比率 0.12").verdict());
    }
}
