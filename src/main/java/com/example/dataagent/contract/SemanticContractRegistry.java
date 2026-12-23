package com.example.dataagent.contract;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * 语义层契约注册表：指标、计算逻辑、维度与查询定义的唯一权威来源。
 *
 * <p>为什么按租户分区并拒绝同标识冲突：多租户下若允许静默覆盖同标识口径，
 * 一个租户的口径污染会跨租户扩散，且冲突发生时没人知道该信哪个定义。
 */
public class SemanticContractRegistry {

    private final Map<String, TenantContracts> byTenant = new LinkedHashMap<>();

    /** 单个租户的语义层契约集合。 */
    private static final class TenantContracts {
        private final Map<String, MetricContract> metrics = new LinkedHashMap<>();
        private final Map<String, CalculationDefinition> calculations = new LinkedHashMap<>();
        private final Map<String, DimensionDefinition> dimensions = new LinkedHashMap<>();
        private final Map<String, QueryDefinition> queries = new LinkedHashMap<>();
    }

    private TenantContracts of(String tenant) {
        String key = tenant == null || tenant.isBlank()
                ? com.example.dataagent.semantic.SemanticRegistry.DEFAULT_TENANT : tenant;
        return byTenant.computeIfAbsent(key, ignored -> new TenantContracts());
    }

    /**
     * 登记权威指标定义，同标识可更新版本但 MUST 保持口径等价。
     *
     * <p>为什么允许显式版本更新：数据库覆盖源会在运行时升级指标版本，
     * 若一律拒绝更新会让合法口径演进无法落地；但表达式、过滤与维度不得静默改变。
     *
     * @param tenant 租户
     * @param contract 指标契约
     * @throws IllegalArgumentException 同标识口径冲突时
     */
    public void registerMetric(String tenant, MetricContract contract) {
        Map<String, MetricContract> metrics = of(tenant).metrics;
        MetricContract existing = metrics.get(contract.name());
        if (existing != null && !sameCaliber(existing, contract)) {
            throw new IllegalArgumentException("指标 " + contract.name()
                    + " 与权威口径冲突：已注册版本 " + existing.version());
        }
        metrics.put(contract.name(), contract);
    }

    /** 口径等价判据：表达式、强制过滤与维度一致，仅允许版本演进。 */
    private static boolean sameCaliber(MetricContract left, MetricContract right) {
        return left.expression().equals(right.expression())
                && left.requiredFilters().equals(right.requiredFilters())
                && left.dimensions().equals(right.dimensions());
    }

    /**
     * 权威覆盖源显式升级口径，版本号在原版本基础上递增。
     *
     * <p>为什么与 registerMetric 分开：数据库覆盖源是授权的真源升级通道，
     * 必须能演进口径；而本地私自定义只能登记等价口径，不能静默改写真源。
     * 拆成两个方法让调用点显式表达「这是授权升级」，避免绕过冲突检查。
     *
     * @param tenant 租户
     * @param contract 新口径契约
     * @return 升级后的契约（含递增版本）
     */
    public MetricContract applyAuthoritativeMetric(String tenant, MetricContract contract) {
        MetricContract existing = metric(tenant, contract.name()).orElse(null);
        String nextVersion = existing == null ? contract.version()
                : String.valueOf(Integer.parseInt(existing.version()) + 1);
        MetricContract upgraded = new MetricContract(contract.name(), contract.expression(),
                contract.requiredFilters(), contract.dimensions(), nextVersion);
        of(tenant).metrics.put(upgraded.name(), upgraded);
        return upgraded;
    }

    /**
     * 登记计算逻辑。
     *
     * @param tenant 租户
     * @param definition 计算定义
     */
    public void registerCalculation(String tenant, CalculationDefinition definition) {
        of(tenant).calculations.put(definition.name(), definition);
    }

    /**
     * 登记维度定义。
     *
     * @param tenant 租户
     * @param definition 维度定义
     */
    public void registerDimension(String tenant, DimensionDefinition definition) {
        of(tenant).dimensions.put(definition.name(), definition);
    }

    /**
     * 登记查询定义，必须绑定已登记的权威指标。
     *
     * @param tenant 租户
     * @param definition 查询定义
     * @throws IllegalArgumentException 绑定的指标未发布时
     */
    public void registerQuery(String tenant, QueryDefinition definition) {
        if (metric(tenant, definition.metricName()).isEmpty()) {
            throw new IllegalArgumentException("查询定义 " + definition.name()
                    + " 引用未发布指标：" + definition.metricName());
        }
        of(tenant).queries.put(definition.name(), definition);
    }

    public Optional<MetricContract> metric(String tenant, String name) {
        return Optional.ofNullable(of(tenant).metrics.get(name));
    }

    public Optional<CalculationDefinition> calculation(String tenant, String name) {
        return Optional.ofNullable(of(tenant).calculations.get(name));
    }

    public Optional<DimensionDefinition> dimension(String tenant, String name) {
        return Optional.ofNullable(of(tenant).dimensions.get(name));
    }

    public Optional<QueryDefinition> query(String tenant, String name) {
        return Optional.ofNullable(of(tenant).queries.get(name));
    }

    /**
     * 注册指标、计算、维度与查询的便捷方法。
     *
     * @param tenant 租户
     * @param contract 指标契约
     * @param calculation 计算逻辑，可空
     * @param dimensions 维度集合，可空
     * @param query 查询定义，可空
     */
    public void registerAll(String tenant, MetricContract contract,
                            CalculationDefinition calculation,
                            List<DimensionDefinition> dimensions,
                            QueryDefinition query) {
        registerMetric(tenant, contract);
        if (calculation != null) {
            registerCalculation(tenant, calculation);
        }
        if (dimensions != null) {
            dimensions.forEach(dimension -> registerDimension(tenant, dimension));
        }
        if (query != null) {
            registerQuery(tenant, query);
        }
    }
}
