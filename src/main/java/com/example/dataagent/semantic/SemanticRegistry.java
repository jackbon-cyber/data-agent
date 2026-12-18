package com.example.dataagent.semantic;

import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * 语义注册表：对象、关系、指标的唯一来源。
 *
 * <p>为什么单一来源：口径若在文档和代码里各存一份，不一致时没人知道该信谁。
 */
public class SemanticRegistry {

    private final Map<String, String> objects = new LinkedHashMap<>();
    private final Map<String, Relationship> relationships = new LinkedHashMap<>();
    private final Map<String, MetricDefinition> metrics = new LinkedHashMap<>();

    /**
     * 注册一个业务对象。
     *
     * @param name 对象名
     * @param description 一句话说明
     */
    public void registerObject(String name, String description) {
        if (name == null || name.isBlank()) {
            throw new IllegalArgumentException("对象必须有名字");
        }
        objects.put(name, description == null ? "" : description);
    }

    /**
     * 注册关系。关系自身会校验粒度与基数。
     *
     * @param relationship 关系契约
     */
    public void registerRelationship(Relationship relationship) {
        relationships.put(relationship.name(), relationship);
    }

    /**
     * 注册指标。
     *
     * @param metric 指标口径
     */
    public void registerMetric(MetricDefinition metric) {
        metrics.put(metric.name(), metric);
    }

    public Optional<MetricDefinition> metric(String name) {
        return Optional.ofNullable(metrics.get(name));
    }

    public Optional<Relationship> relationship(String name) {
        return Optional.ofNullable(relationships.get(name));
    }

    public Set<String> objectNames() {
        return new LinkedHashSet<>(objects.keySet());
    }

    public Set<String> metricNames() {
        return new LinkedHashSet<>(metrics.keySet());
    }
}
