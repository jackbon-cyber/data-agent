package com.example.dataagent.store;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.example.dataagent.semantic.MetricDefinition;
import com.example.dataagent.semantic.SemanticRegistry;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * 数据库覆盖源必须优先于文件，且非法定义不得污染已有口径。
 */
class JdbcOntologyOverrideTest {

    private JdbcOntologyOverride override() {
        JdbcOntologyOverride override =
                new JdbcOntologyOverride("jdbc:h2:mem:ontology-override;DB_CLOSE_DELAY=-1", "sa", "");
        override.init();
        return override;
    }

    @Test
    void databaseOverridesFileDefinition() {
        SemanticRegistry registry = new SemanticRegistry();
        registry.registerMetric("acme", new MetricDefinition("有效点击率", "旧表达式", List.of(), List.of()));
        override().upsert("acme", new MetricDefinition("有效点击率", "新表达式", List.of("is_test_account = 0"), List.of()));

        override().apply(registry);

        assertEquals("新表达式", registry.metric("acme", "有效点击率").orElseThrow().expression());
        assertEquals(List.of("is_test_account = 0"),
                registry.metric("acme", "有效点击率").orElseThrow().requiredFilters());
    }

    @Test
    void invalidDefinitionIsRejectedAndOldValueKept() {
        JdbcOntologyOverride override = override();
        override.upsert("acme", new MetricDefinition("m", "a / b", List.of(), List.of()));

        assertThrows(IllegalArgumentException.class,
                () -> override.upsert("acme", new MetricDefinition("m", "", List.of(), List.of())));

        SemanticRegistry registry = new SemanticRegistry();
        override.apply(registry);
        assertEquals("a / b", registry.metric("acme", "m").orElseThrow().expression());
    }

    @Test
    void appliesPerTenant() {
        JdbcOntologyOverride override = override();
        override.upsert("acme", new MetricDefinition("m", "a / b", List.of(), List.of()));
        override.upsert("globex", new MetricDefinition("m", "c / d", List.of(), List.of()));

        SemanticRegistry registry = new SemanticRegistry();
        override.apply(registry);

        assertEquals("a / b", registry.metric("acme", "m").orElseThrow().expression());
        assertEquals("c / d", registry.metric("globex", "m").orElseThrow().expression());
    }
}
