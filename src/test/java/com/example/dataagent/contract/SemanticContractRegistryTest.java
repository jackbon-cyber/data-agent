package com.example.dataagent.contract;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.example.dataagent.semantic.MetricDefinition;
import java.util.List;
import org.junit.jupiter.api.Test;

/** 统一语义层契约的口径一致性与冲突拒绝验证。 */
class SemanticContractRegistryTest {

    private final SemanticContractRegistry registry = new SemanticContractRegistry();

    private MetricContract revenue() {
        return new MetricContract("销售收入", "SUM(paid_amount) - SUM(refund_amount)",
                List.of("is_test_account = 0"), List.of("region", "category"), "1");
    }

    @Test
    void sameCaliberIsConsistentAcrossConsumers() {
        registry.registerMetric("tenant-a", revenue());
        MetricDefinition legacy = registry.metric("tenant-a", "销售收入").orElseThrow().toLegacy();
        assertEquals("SUM(paid_amount) - SUM(refund_amount)", legacy.expression());
        assertEquals(List.of("is_test_account = 0"), legacy.requiredFilters());
        assertEquals(MetricContract.from(legacy), revenue());
    }

    @Test
    void conflictingLocalDefinitionIsRejected() {
        registry.registerMetric("tenant-a", revenue());
        MetricContract conflicting = new MetricContract("销售收入", "SUM(paid_amount)",
                List.of("is_test_account = 0"), List.of("region"), "2");
        assertThrows(IllegalArgumentException.class, () -> registry.registerMetric("tenant-a", conflicting));
        assertEquals(revenue(), registry.metric("tenant-a", "销售收入").orElseThrow());
    }

    @Test
    void equivalentCaliberAllowsVersionUpgrade() {
        registry.registerMetric("tenant-a", revenue());
        MetricContract nextVersion = new MetricContract("销售收入", revenue().expression(),
                revenue().requiredFilters(), revenue().dimensions(), "2");
        registry.registerMetric("tenant-a", nextVersion);
        assertEquals("2", registry.metric("tenant-a", "销售收入").orElseThrow().version());
    }

    @Test
    void queryDefinitionRequiresPublishedMetric() {
        QueryDefinition query = new QueryDefinition("区域收入", "未发布指标", List.of("region"), "sales_order", List.of());
        assertThrows(IllegalArgumentException.class, () -> registry.registerQuery("tenant-a", query));
    }

    @Test
    void calculationAndDimensionStayInSemanticLayer() {
        MetricContract metric = revenue();
        registry.registerAll("tenant-a", metric,
                new CalculationDefinition("净收入计算", "paid - refund", 2, metric.requiredFilters()),
                List.of(new DimensionDefinition("region", "sales_order.region", "订单所属区域")),
                new QueryDefinition("区域收入", metric.name(), List.of("region"), "sales_order", List.of()));
        assertTrue(registry.calculation("tenant-a", "净收入计算").isPresent());
        assertTrue(registry.dimension("tenant-a", "region").isPresent());
        assertTrue(registry.query("tenant-a", "区域收入").isPresent());
    }
}
