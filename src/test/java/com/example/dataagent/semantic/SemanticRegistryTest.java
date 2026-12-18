package com.example.dataagent.semantic;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import org.junit.jupiter.api.Test;

class SemanticRegistryTest {

    private SemanticRegistry registry() {
        SemanticRegistry registry = new SemanticRegistry();
        registry.registerObject("factory_order", "生产订单");
        registry.registerObject("production_line", "产线");
        registry.registerMetric(new MetricDefinition(
                "有效点击率", "click_uv / exposure_uv", List.of("is_test_account = 0"), List.of("品类")));
        return registry;
    }

    @Test
    void relationshipWithoutGrainIsRejected() {
        // 没有粒度就无法判断 join 后会不会行数膨胀。
        assertThrows(IllegalArgumentException.class, () -> new Relationship(
                "order_to_line", "factory_order", "production_line", "line_id", "", Cardinality.MANY_TO_ONE));
    }

    @Test
    void relationshipWithoutCardinalityIsRejected() {
        assertThrows(IllegalArgumentException.class, () -> new Relationship(
                "order_to_line", "factory_order", "production_line", "line_id", "一行一个订单", null));
    }

    @Test
    void relationshipWithoutJoinKeyIsRejected() {
        assertThrows(IllegalArgumentException.class, () -> new Relationship(
                "order_to_line", "factory_order", "production_line", "", "一行一个订单", Cardinality.MANY_TO_ONE));
    }

    @Test
    void completeRelationshipIsAccepted() {
        SemanticRegistry registry = registry();
        registry.registerRelationship(new Relationship(
                "order_to_line", "factory_order", "production_line", "line_id", "一行一个订单", Cardinality.MANY_TO_ONE));
        assertTrue(registry.relationship("order_to_line").isPresent());
    }

    @Test
    void metricKeepsRequiredFilters() {
        MetricDefinition metric = registry().metric("有效点击率").orElseThrow();
        assertEquals(List.of("is_test_account = 0"), metric.requiredFilters());
    }

    @Test
    void metricWithoutExpressionIsRejected() {
        assertThrows(IllegalArgumentException.class,
                () -> new MetricDefinition("空表达式", "", List.of(), List.of()));
    }

    @Test
    void unknownMetricIsEmpty() {
        assertTrue(registry().metric("不存在").isEmpty());
    }

    @Test
    void contextOnlyInjectsRelatedItems() {
        // 提问只涉及指标，不该把无关对象塞进来。
        ContextPackage context = new ContextAssembler(registry()).assemble("有效点击率为什么下降");
        assertEquals(1, context.metrics().size());
        assertFalse(context.tables().contains("factory_order"));
        assertEquals(1, context.notes().size());
    }

    @Test
    void contextInjectsMentionedObject() {
        // 召回按注册名匹配，提问里出现对象名才注入。
        ContextPackage context = new ContextAssembler(registry()).assemble("factory_order 的产量下降");
        assertTrue(context.tables().contains("factory_order"));
        assertTrue(context.metrics().isEmpty());
    }

    @Test
    void unrelatedQuestionInjectsNothing() {
        // 只塞无关上下文会让关键约束被淹没。
        ContextPackage context = new ContextAssembler(registry()).assemble("今天天气如何");
        assertTrue(context.metrics().isEmpty());
        assertTrue(context.tables().isEmpty());
    }

    @Test
    void contextRecordsSourceForEveryInjectedItem() {
        ContextPackage context = new ContextAssembler(registry()).assemble("有效点击率 与 factory_order");
        assertEquals(context.metrics().size() + context.tables().size(), context.notes().size());
    }
}
