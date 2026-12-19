package com.example.dataagent.intent;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.example.dataagent.generate.QueryIntent;
import com.example.dataagent.semantic.SemanticRegistry;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * 意图解析：模型可以猜，但本体说了算。
 *
 * <p>为什么必须过校验：模型编造列名时会生成一条语法正确、口径全错的 SQL。
 */
class ValidatedIntentResolverTest {

    private SemanticRegistry registry() {
        SemanticRegistry registry = new SemanticRegistry();
        registry.registerObject("search_event", "搜索事件");
        registry.registerColumns("search_event", List.of("id", "category", "exposure_uv", "click_uv"));
        registry.registerMetric(new com.example.dataagent.semantic.MetricDefinition(
                "有效点击率", "sum(click_uv) / sum(exposure_uv)", List.of(), List.of("category")));
        return registry;
    }

    private QueryIntent explicit() {
        return new QueryIntent("有效点击率", "search_event", "category", List.of());
    }

    @Test
    void acceptsValidLlmIntent() {
        IntentResolver llm = (question, fallback) ->
                new ResolvedIntent(new QueryIntent("有效点击率", "search_event", "category", List.of()), IntentSource.LLM);
        ResolvedIntent resolved = new ValidatedIntentResolver(registry(), llm).resolve("按品类看点击率", explicit());
        assertEquals(IntentSource.LLM, resolved.source());
    }

    @Test
    void fabricatedMetricIsRejected() {
        IntentResolver llm = (question, fallback) ->
                new ResolvedIntent(new QueryIntent("不存在的指标", "search_event", null, List.of()), IntentSource.LLM);
        IllegalArgumentException error = assertThrows(IllegalArgumentException.class,
                () -> new ValidatedIntentResolver(registry(), llm).resolve("随便问", null));
        assertTrue(error.getMessage().contains("不存在的指标"));
    }

    @Test
    void fabricatedColumnIsRejected() {
        IntentResolver llm = (question, fallback) ->
                new ResolvedIntent(new QueryIntent(null, "search_event", "不存在的列", List.of()), IntentSource.LLM);
        IllegalArgumentException error = assertThrows(IllegalArgumentException.class,
                () -> new ValidatedIntentResolver(registry(), llm).resolve("随便问", null));
        assertTrue(error.getMessage().contains("不存在的列"));
    }

    @Test
    void fallsBackToExplicitWhenLlmFails() {
        // 模型不可用时不能用「猜一个指标」继续。
        IntentResolver failing = (question, fallback) -> {
            throw new IllegalArgumentException("模型超时");
        };
        ResolvedIntent resolved = new ValidatedIntentResolver(registry(), failing).resolve("问题", explicit());
        assertEquals(IntentSource.EXPLICIT, resolved.source());
        assertEquals("有效点击率", resolved.intent().metric());
    }

    @Test
    void withoutExplicitParametersFailureIsNotSwallowed() {
        IntentResolver failing = (question, fallback) -> {
            throw new IllegalArgumentException("模型超时");
        };
        assertThrows(IllegalArgumentException.class,
                () -> new ValidatedIntentResolver(registry(), failing).resolve("问题", null));
    }

    @Test
    void explicitResolverNeverProducesSql() {
        ResolvedIntent resolved = new ExplicitIntentResolver().resolve("问题", explicit());
        assertEquals(IntentSource.EXPLICIT, resolved.source());
        assertFalse(String.valueOf(resolved.intent()).toUpperCase().contains("SELECT"));
    }
}
