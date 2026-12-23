package com.example.dataagent.semantic;

import com.example.dataagent.contract.MetricContract;
import com.example.dataagent.contract.SemanticContractRegistry;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * 语义注册表：对象、关系、指标的唯一来源。
 *
 * <p>为什么单一来源：口径若在文档和代码里各存一份，不一致时没人知道该信谁。
 *
 * <p>为什么按租户分区：多租户如果只在入口校验身份、元数据仍然全局共享，
 * 一个租户就能借用另一个租户的口径与列名。
 */
public class SemanticRegistry {

    /** 未指定租户时的默认租户，兼容旧调用。 */
    public static final String DEFAULT_TENANT = "default";

    private final Map<String, TenantOntology> byTenant = new LinkedHashMap<>();
    private final SemanticContractRegistry contracts = new SemanticContractRegistry();

    /** 统一语义层契约注册表：指标口径的唯一权威来源。 */
    public SemanticContractRegistry contracts() {
        return contracts;
    }

    /** 单个租户的元数据集合。 */
    private static final class TenantOntology {
        private final Map<String, String> objects = new LinkedHashMap<>();
        private final Map<String, List<String>> objectColumns = new LinkedHashMap<>();
        private final Map<String, Relationship> relationships = new LinkedHashMap<>();
        private final Map<String, MetricDefinition> metrics = new LinkedHashMap<>();
    }

    private TenantOntology of(String tenant) {
        String key = tenant == null || tenant.isBlank() ? DEFAULT_TENANT : tenant;
        return byTenant.computeIfAbsent(key, ignored -> new TenantOntology());
    }

    /**
     * 注册一个业务对象。
     *
     * @param tenant 租户
     * @param name 对象名
     * @param description 一句话说明
     */
    public void registerObject(String tenant, String name, String description) {
        if (name == null || name.isBlank()) {
            throw new IllegalArgumentException("对象必须有名字");
        }
        of(tenant).objects.put(name, description == null ? "" : description);
    }

    /**
     * 注册对象的列。列名是模型最容易编造的东西，必须显式给出。
     *
     * @param tenant 租户
     * @param object 对象名
     * @param columns 列名
     */
    public void registerColumns(String tenant, String object, List<String> columns) {
        of(tenant).objectColumns.put(object, List.copyOf(columns));
    }

    /**
     * 取某对象的列。
     *
     * @param tenant 租户
     * @param object 对象名
     * @return 列名，未注册时为空列表
     */
    public List<String> columns(String tenant, String object) {
        return of(tenant).objectColumns.getOrDefault(object, List.of());
    }

    /**
     * 注册关系。关系自身会校验粒度与基数。
     *
     * @param tenant 租户
     * @param relationship 关系契约
     */
    public void registerRelationship(String tenant, Relationship relationship) {
        of(tenant).relationships.put(relationship.name(), relationship);
    }

    /**
     * 注册指标。
     *
     * @param tenant 租户
     * @param metric 指标口径
     */
    public void registerMetric(String tenant, MetricDefinition metric) {
        contracts.registerMetric(tenant, MetricContract.from(metric));
        of(tenant).metrics.put(metric.name(), metric);
    }

    /**
     * 由授权覆盖源升级指标口径，并同步递增契约版本。
     *
     * @param tenant 租户
     * @param metric 新指标口径
     */
    public void applyAuthoritativeMetric(String tenant, MetricDefinition metric) {
        contracts.applyAuthoritativeMetric(tenant, MetricContract.from(metric));
        of(tenant).metrics.put(metric.name(), metric);
    }

    public Optional<MetricDefinition> metric(String tenant, String name) {
        return Optional.ofNullable(of(tenant).metrics.get(name));
    }

    public Optional<Relationship> relationship(String tenant, String name) {
        return Optional.ofNullable(of(tenant).relationships.get(name));
    }

    public Set<String> objectNames(String tenant) {
        return new LinkedHashSet<>(of(tenant).objects.keySet());
    }

    public Set<String> metricNames(String tenant) {
        return new LinkedHashSet<>(of(tenant).metrics.keySet());
    }

    /** 已登记元数据的租户。 */
    public Set<String> tenants() {
        return new LinkedHashSet<>(byTenant.keySet());
    }

    // ---------- 兼容旧调用的默认租户方法 ----------

    public void registerObject(String name, String description) {
        registerObject(DEFAULT_TENANT, name, description);
    }

    public void registerColumns(String object, List<String> columns) {
        registerColumns(DEFAULT_TENANT, object, columns);
    }

    public List<String> columns(String object) {
        return columns(DEFAULT_TENANT, object);
    }

    public void registerRelationship(Relationship relationship) {
        registerRelationship(DEFAULT_TENANT, relationship);
    }

    public void registerMetric(MetricDefinition metric) {
        registerMetric(DEFAULT_TENANT, metric);
    }

    public Optional<MetricDefinition> metric(String name) {
        return metric(DEFAULT_TENANT, name);
    }

    public Optional<Relationship> relationship(String name) {
        return relationship(DEFAULT_TENANT, name);
    }

    public Set<String> objectNames() {
        return objectNames(DEFAULT_TENANT);
    }

    public Set<String> metricNames() {
        return metricNames(DEFAULT_TENANT);
    }
}
