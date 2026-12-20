package com.example.dataagent.web;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.example.dataagent.demo.DemoData;
import com.example.dataagent.generate.QueryExecutor;
import com.example.dataagent.intent.ExplicitIntentResolver;
import com.example.dataagent.intent.ValidatedIntentResolver;
import com.example.dataagent.semantic.MetricDefinition;
import com.example.dataagent.semantic.SemanticRegistry;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * 租户必须一路传到元数据读取，不能只停留在入口鉴权。
 *
 * <p>为什么这些断言是必要的：注册表按租户分区的实现早就存在，
 * 但线上从未使用它，于是「多租户」只在「谁能调用」上成立，
 * 在「能看到什么口径」上不成立。
 */
class TenantContextTest {

    private SemanticRegistry twoTenants() {
        SemanticRegistry registry = new SemanticRegistry();
        registry.registerObject("acme", "search_event", "A 的搜索事件");
        registry.registerColumns("acme", "search_event", List.of("id", "category", "exposure_uv", "click_uv"));
        registry.registerMetric("acme", new MetricDefinition(
                "点击率", "sum(click_uv) / sum(exposure_uv)", List.of(), List.of("category")));

        registry.registerObject("globex", "search_event", "B 的搜索事件");
        registry.registerColumns("globex", "search_event", List.of("id", "region", "exposure_uv", "click_uv"));
        registry.registerMetric("globex", new MetricDefinition(
                "点击率", "sum(click_uv) / sum(exposure_uv)", List.of(), List.of("region")));
        return registry;
    }

    private AnalysisService service(SemanticRegistry registry) {
        AnalysisService service = new AnalysisService(registry, new QueryExecutor(DemoData.create()));
        // 装配线上同款的解析链：显式参数也要过本体验证。
        service.useIntentResolver(new ValidatedIntentResolver(registry, new ExplicitIntentResolver()));
        return service;
    }

    @Test
    void eachTenantSeesItsOwnDimension() {
        SemanticRegistry registry = twoTenants();
        // acme 的维度是 category。
        AnalysisResponse acme = service(registry).analyze(
                "acme", "点击率", "点击率", "search_event", "category", List.of());
        assertTrue(acme.sql().toLowerCase().contains("category"), acme.sql());

        // globex 只有 region，同样的 category 必须被拒绝。
        IllegalArgumentException wrongColumn = assertThrows(IllegalArgumentException.class,
                () -> service(registry).analyze(
                        "globex", "点击率", "点击率", "search_event", "category", List.of()));
        assertTrue(wrongColumn.getMessage().contains("category"), wrongColumn.getMessage());
    }

    @Test
    void tenantWithoutOntologyDoesNotSeeAnotherTenantsMetric() {
        SemanticRegistry registry = twoTenants();
        IllegalArgumentException error = assertThrows(IllegalArgumentException.class,
                () -> service(registry).analyze(
                        "empty-tenant", "点击率", "点击率", "search_event", null, List.of()));
        assertTrue(error.getMessage().contains("点击率"), error.getMessage());
    }

    @Test
    void missingTenantIsRejectedInsteadOfFallingBack() {
        SemanticRegistry registry = twoTenants();
        IllegalArgumentException blank = assertThrows(IllegalArgumentException.class,
                () -> service(registry).analyze("  ", "点击率", "点击率", "search_event", null, List.of()));
        assertTrue(blank.getMessage().contains("租户"), blank.getMessage());

        IllegalArgumentException missing = assertThrows(IllegalArgumentException.class,
                () -> service(registry).analyze(null, "点击率", "点击率", "search_event", null, List.of()));
        assertTrue(missing.getMessage().contains("租户"), missing.getMessage());
    }

    @Test
    void defaultTenantOverloadStillWorksForDemo() {
        // 旧签名保留给演示与评测，行为不变。
        SemanticRegistry registry = new SemanticRegistry();
        registry.registerObject("search_event", "搜索事件");
        registry.registerColumns("search_event", List.of("id", "category", "exposure_uv", "click_uv"));
        AnalysisResponse response = service(registry).analyze(
                "随便看看", null, "search_event", null, List.of());
        assertFalse(response.sql().isBlank());
    }
}
