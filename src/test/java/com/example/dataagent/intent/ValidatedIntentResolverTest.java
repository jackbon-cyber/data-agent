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

    private static final String TENANT = SemanticRegistry.DEFAULT_TENANT;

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

    /** 固定返回某个意图的解析器。 */
    private IntentResolver returning(QueryIntent intent, IntentSource source) {
        return (tenant, question, fallback) -> new ResolvedIntent(intent, source);
    }

    /** 总是失败的解析器。 */
    private IntentResolver failing() {
        return (tenant, question, fallback) -> {
            throw new IllegalArgumentException("模型超时");
        };
    }

    @Test
    void acceptsValidLlmIntent() {
        IntentResolver llm = returning(
                new QueryIntent("有效点击率", "search_event", "category", List.of()), IntentSource.LLM);
        ResolvedIntent resolved = new ValidatedIntentResolver(registry(), llm)
                .resolve(TENANT, "按品类看点击率", explicit());
        assertEquals(IntentSource.LLM, resolved.source());
    }

    @Test
    void fabricatedMetricIsRejected() {
        IntentResolver llm = returning(
                new QueryIntent("不存在的指标", "search_event", null, List.of()), IntentSource.LLM);
        IllegalArgumentException error = assertThrows(IllegalArgumentException.class,
                () -> new ValidatedIntentResolver(registry(), llm).resolve(TENANT, "随便问", null));
        assertTrue(error.getMessage().contains("不存在的指标"));
    }

    @Test
    void fabricatedColumnIsRejected() {
        IntentResolver llm = returning(
                new QueryIntent(null, "search_event", "不存在的列", List.of()), IntentSource.LLM);
        IllegalArgumentException error = assertThrows(IllegalArgumentException.class,
                () -> new ValidatedIntentResolver(registry(), llm).resolve(TENANT, "随便问", null));
        assertTrue(error.getMessage().contains("不存在的列"));
    }

    @Test
    void fabricatedTableIsRejected() {
        // 表名编造时，必须指出是表，而不是用「该表没有列」误导人。
        IntentResolver llm = returning(
                new QueryIntent(null, "不存在的表", "category", List.of()), IntentSource.LLM);
        IllegalArgumentException error = assertThrows(IllegalArgumentException.class,
                () -> new ValidatedIntentResolver(registry(), llm).resolve(TENANT, "随便问", null));
        assertTrue(error.getMessage().contains("未知表"), error.getMessage());
        assertTrue(error.getMessage().contains("不存在的表"), error.getMessage());
    }

    @Test
    void fallsBackToExplicitWhenLlmFails() {
        // 模型不可用时不能用「猜一个指标」继续。
        ResolvedIntent resolved = new ValidatedIntentResolver(registry(), failing())
                .resolve(TENANT, "问题", explicit());
        assertEquals(IntentSource.EXPLICIT, resolved.source());
        assertEquals("有效点击率", resolved.intent().metric());
    }

    @Test
    void withoutExplicitParametersFailureIsNotSwallowed() {
        assertThrows(IllegalArgumentException.class,
                () -> new ValidatedIntentResolver(registry(), failing()).resolve(TENANT, "问题", null));
    }

    @Test
    void validationUsesTheRequestTenant() {
        // 同一个指标名在不同租户下不同：globex 没有注册它，必须被拒绝。
        SemanticRegistry registry = registry();
        registry.registerObject("globex", "search_event", "B 的搜索事件");
        registry.registerColumns("globex", "search_event", List.of("id", "region"));
        IntentResolver llm = returning(
                new QueryIntent("有效点击率", "search_event", "category", List.of()), IntentSource.LLM);

        // acme 视图（default 租户）可见。
        assertEquals(IntentSource.LLM, new ValidatedIntentResolver(registry, llm)
                .resolve(TENANT, "问题", explicit()).source());
        // globex 下该指标不存在，且 category 不在其列里，必须拒绝。
        assertThrows(IllegalArgumentException.class, () -> new ValidatedIntentResolver(registry, llm)
                .resolve("globex", "问题", null));
    }

    @Test
    void explicitResolverNeverProducesSql() {
        ResolvedIntent resolved = new ExplicitIntentResolver().resolve(TENANT, "问题", explicit());
        assertEquals(IntentSource.EXPLICIT, resolved.source());
        assertFalse(String.valueOf(resolved.intent()).toUpperCase().contains("SELECT"));
    }
}
