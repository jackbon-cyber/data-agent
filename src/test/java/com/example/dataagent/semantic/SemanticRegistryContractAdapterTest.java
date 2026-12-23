package com.example.dataagent.semantic;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.example.dataagent.contract.SemanticContractRegistry;
import java.util.List;
import org.junit.jupiter.api.Test;

/** 旧语义注册表委托统一契约后的向后兼容与冲突拒绝验证。 */
class SemanticRegistryContractAdapterTest {

    @Test
    void legacyRegistryAndContractRegistryShareSameCaliber() {
        SemanticRegistry registry = new SemanticRegistry();
        SemanticContractRegistry contracts = registry.contracts();
        MetricDefinition metric = new MetricDefinition(
                "销售收入", "SUM(paid_amount)", List.of("is_test_account = 0"), List.of("region"));
        registry.registerMetric("acme", metric);

        assertEquals(metric, registry.metric("acme", "销售收入").orElseThrow());
        assertEquals(metric.expression(), contracts.metric("acme", "销售收入").orElseThrow().expression());
        assertEquals(List.of("is_test_account = 0"),
                contracts.metric("acme", "销售收入").orElseThrow().requiredFilters());
    }

    @Test
    void conflictingDefinitionDoesNotOverrideAuthoritativeCaliber() {
        SemanticRegistry registry = new SemanticRegistry();
        registry.registerMetric("acme", new MetricDefinition(
                "销售收入", "SUM(paid_amount)", List.of("is_test_account = 0"), List.of("region")));

        assertThrows(IllegalArgumentException.class, () -> registry.registerMetric("acme",
                new MetricDefinition("销售收入", "SUM(refund_amount)", List.of(), List.of("region"))));
        assertEquals("SUM(paid_amount)", registry.metric("acme", "销售收入").orElseThrow().expression());
    }

    @Test
    void loadDelegatesToContractRegistry() {
        SemanticRegistry registry = new SemanticRegistry();
        com.fasterxml.jackson.databind.JsonNode root = new com.fasterxml.jackson.databind.ObjectMapper()
                .valueToTree(java.util.Map.of("metrics", List.of(java.util.Map.of(
                        "name", "有效点击率", "expression", "click_uv / exposure_uv",
                        "requiredFilters", List.of("is_test_account = 0"), "dimensions", List.of("品类")))));
        OntologyLoader.load(registry, "acme", root);
        assertEquals("click_uv / exposure_uv",
                registry.contracts().metric("acme", "有效点击率").orElseThrow().expression());
    }
}
