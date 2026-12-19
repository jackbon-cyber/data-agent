package com.example.dataagent.semantic;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;

/**
 * 元数据必须按租户隔离。
 *
 * <p>为什么：只隔离错题不隔离本体，租户 A 仍然能借用租户 B 的口径，
 * 那只是名义上的多租户。
 */
class TenantSemanticRegistryTest {

    @Test
    void tenantsAreIsolated() {
        SemanticRegistry registry = new SemanticRegistry();
        registry.registerMetric("acme", new MetricDefinition(
                "有效点击率", "sum(click_uv) / sum(exposure_uv)", List.of("is_test_account = 0"), List.of("category")));
        registry.registerMetric("globex", new MetricDefinition(
                "不良率", "sum(defect_qty) / sum(good_qty)", List.of(), List.of("line_id")));

        assertEquals(Set.of("有效点击率"), registry.metricNames("acme"));
        assertEquals(Set.of("不良率"), registry.metricNames("globex"));
        assertTrue(registry.metric("acme", "不良率").isEmpty());
    }

    @Test
    void unknownObjectHasNoColumns() {
        SemanticRegistry registry = new SemanticRegistry();
        registry.registerColumns("globex", "secret_table", List.of("secret_column"));
        // 未在该租户下注册的对象必须视为不存在，而不是返回别人的列。
        assertTrue(registry.columns("acme", "secret_table").isEmpty());
        assertEquals(List.of("secret_column"), registry.columns("globex", "secret_table"));
    }

    @Test
    void contractValidationStillAppliesPerTenant() {
        SemanticRegistry registry = new SemanticRegistry();
        assertThrows(IllegalArgumentException.class, () -> registry.registerRelationship("acme",
                new Relationship("r", "a", "b", "id", "", Cardinality.MANY_TO_ONE)));
    }

    @Test
    void legacySingleArgumentMethodsUseDefaultTenant() {
        // 旧代码不该因为引入租户就全部改签名。
        SemanticRegistry registry = new SemanticRegistry();
        registry.registerMetric(new MetricDefinition("m", "a / b", List.of(), List.of()));
        assertEquals(Set.of("m"), registry.metricNames(SemanticRegistry.DEFAULT_TENANT));
        assertTrue(registry.metric("m").isPresent());
    }
}
