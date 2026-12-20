package com.example.dataagent.verify;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.example.dataagent.semantic.MetricDefinition;
import java.math.BigDecimal;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * 复核原文到结构化结论的解析。
 *
 * <p>为什么外层容错、内容严格：格式噪声不该冒充结论分歧，
 * 但把 "约 12%" 猜成 12 正是最危险的「看起来对」。
 */
class ConclusionParserTest {

    private final MetricDefinition metric = new MetricDefinition(
            "有效点击率", "sum(click_uv) / sum(exposure_uv)", List.of(), List.of("category"));

    @Test
    void parsesPlainJson() {
        StructuredConclusion parsed = ConclusionParser.parse("""
                {"metricName":"有效点击率","values":{"rate":0.1234},
                 "dimensions":{"category":"餐饮"},"assertion":"DECREASE","conclusion":"餐饮点击率 0.1234 最低"}
                """, metric);
        assertNotNull(parsed);
        assertEquals("有效点击率", parsed.metricName());
        assertEquals(0, new BigDecimal("0.1234").compareTo(parsed.values().get("rate")));
        assertEquals("餐饮", parsed.dimensions().get("category"));
        assertEquals(AssertionType.DECREASE, parsed.assertion());
    }

    @Test
    void toleratesCodeFenceAndProse() {
        // 模型最常见的两种包装：代码块与前后解释。
        StructuredConclusion parsed = ConclusionParser.parse("""
                以下是我的独立结论：
                ```json
                {"values":{"rate":0.5},"assertion":"EQUALS","conclusion":"点击率 0.5"}
                ```
                请核对。
                """, metric);
        assertNotNull(parsed, "代码块包装不应导致解析失败");
        assertEquals(0, new BigDecimal("0.5").compareTo(parsed.values().get("rate")));
        // 模型没给口径名时，用本次复核的口径名。
        assertEquals("有效点击率", parsed.metricName());
    }

    @Test
    void nestedObjectsDoNotTruncate() {
        StructuredConclusion parsed = ConclusionParser.parse(
                "{\"values\":{\"rate\":1.5},\"dimensions\":{\"category\":\"餐饮\"},\"conclusion\":\"x\"}", metric);
        assertNotNull(parsed);
        assertEquals("餐饮", parsed.dimensions().get("category"));
    }

    @Test
    void textualNumbersAreAccepted() {
        StructuredConclusion parsed = ConclusionParser.parse(
                "{\"values\":{\"rate\":\"0.25\"},\"conclusion\":\"x\"}", metric);
        assertNotNull(parsed);
        assertEquals(0, new BigDecimal("0.25").compareTo(parsed.values().get("rate")));
    }

    @Test
    void nonNumericTextIsNotGuessedIntoNumber() {
        StructuredConclusion parsed = ConclusionParser.parse(
                "{\"values\":{\"rate\":\"约 12%\"},\"conclusion\":\"x\"}", metric);
        // 唯一的值不是数字：宁可不给结论，也不把 "约 12%" 猜成 12。
        assertNull(parsed);
    }

    @Test
    void missingValuesIsNull() {
        assertNull(ConclusionParser.parse("{\"conclusion\":\"看起来下降了\"}", metric));
    }

    @Test
    void pureProseIsNull() {
        assertNull(ConclusionParser.parse("点击率下降了，因为餐饮品类曝光减少。", metric));
    }

    @Test
    void unknownAssertionFallsBackToUnknown() {
        StructuredConclusion parsed = ConclusionParser.parse(
                "{\"values\":{\"rate\":1},\"assertion\":\"看起来像下降\",\"conclusion\":\"x\"}", metric);
        assertNotNull(parsed);
        assertEquals(AssertionType.UNKNOWN, parsed.assertion());
    }

    @Test
    void bracesInsideStringsDoNotConfuseExtraction() {
        StructuredConclusion parsed = ConclusionParser.parse(
                "{\"values\":{\"rate\":1},\"conclusion\":\"维度 {category} 的值为餐饮\"}", metric);
        assertNotNull(parsed);
        assertTrue(parsed.displayText().contains("{category}"));
    }
}
