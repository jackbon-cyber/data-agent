package com.example.dataagent.store;

import com.example.dataagent.semantic.MetricDefinition;
import com.example.dataagent.semantic.SemanticRegistry;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * 用数据库中的定义覆盖本体。
 *
 * <p>为什么需要覆盖：口径会随业务变化，而文件通常跟代码一起发版。
 * 优先级是 数据库 &gt; 文件 &gt; 内置演示。
 *
 * <p>为什么写库也要过校验：覆盖源是后门最常见的位置，
 * 一条非法定义必须在这里被拒绝，并保留旧定义。
 */
public class JdbcOntologyOverride {

    /** 维度与过滤在列里以逗号分隔存放。 */
    private static final String SEPARATOR = ",";

    private final String jdbcUrl;
    private final String user;
    private final String password;

    public JdbcOntologyOverride(String jdbcUrl, String user, String password) {
        this.jdbcUrl = jdbcUrl;
        this.user = user;
        this.password = password;
    }

    /** 建表，幂等。 */
    public void init() {
        try (Connection connection = open(); Statement statement = connection.createStatement()) {
            statement.execute("""
                    create table if not exists ontology_metric (
                      tenant varchar(64),
                      name varchar(128),
                      expression varchar(512),
                      required_filters varchar(512),
                      dimensions varchar(512),
                      updated_at timestamp default current_timestamp,
                      primary key (tenant, name))
                    """);
        } catch (SQLException e) {
            throw new IllegalStateException("初始化本体覆盖表失败", e);
        }
    }

    /**
     * 写入一条覆盖定义。非法定义会被拒绝，且不影响已有值。
     *
     * <p>为什么不用 MERGE：H2、PostgreSQL、MySQL 的 MERGE 语法各不相同，
     * 「先更新、没命中再插入」是三者都支持的最小公分母。
     *
     * @param tenant 租户
     * @param metric 指标
     */
    public void upsert(String tenant, MetricDefinition metric) {
        // 先构造一次：非法定义在写库之前就抛异常。
        new MetricDefinition(metric.name(), metric.expression(), metric.requiredFilters(), metric.dimensions());
        String update = """
                update ontology_metric set expression = ?, required_filters = ?, dimensions = ?
                where tenant = ? and name = ?
                """;
        String insert = """
                insert into ontology_metric (expression, required_filters, dimensions, tenant, name)
                values (?,?,?,?,?)
                """;
        try (Connection connection = open()) {
            int changed;
            try (PreparedStatement statement = connection.prepareStatement(update)) {
                bind(statement, metric, tenant);
                changed = statement.executeUpdate();
            }
            if (changed == 0) {
                try (PreparedStatement statement = connection.prepareStatement(insert)) {
                    bind(statement, metric, tenant);
                    statement.executeUpdate();
                }
            }
        } catch (SQLException e) {
            throw new IllegalStateException("写入本体覆盖失败", e);
        }
    }

    private void bind(PreparedStatement statement, MetricDefinition metric, String tenant) throws SQLException {
        statement.setString(1, metric.expression());
        statement.setString(2, String.join(SEPARATOR, metric.requiredFilters()));
        statement.setString(3, String.join(SEPARATOR, metric.dimensions()));
        statement.setString(4, tenant);
        statement.setString(5, metric.name());
    }

    /**
     * 把库中的定义应用到注册表（覆盖文件里同名的指标）。
     *
     * @param registry 注册表
     * @return 应用的条数
     */
    public int apply(SemanticRegistry registry) {
        List<MetricDefinition> rows = new ArrayList<>();
        List<String> tenants = new ArrayList<>();
        try (Connection connection = open();
             Statement statement = connection.createStatement();
             ResultSet rs = statement.executeQuery(
                     "select tenant, name, expression, required_filters, dimensions from ontology_metric")) {
            while (rs.next()) {
                tenants.add(rs.getString("tenant"));
                rows.add(new MetricDefinition(
                        rs.getString("name"),
                        rs.getString("expression"),
                        split(rs.getString("required_filters")),
                        split(rs.getString("dimensions"))));
            }
        } catch (SQLException e) {
            throw new IllegalStateException("读取本体覆盖失败", e);
        }
        for (int i = 0; i < rows.size(); i++) {
            registry.applyAuthoritativeMetric(tenants.get(i), rows.get(i));
        }
        return rows.size();
    }

    private List<String> split(String raw) {
        if (raw == null || raw.isBlank()) {
            return List.of();
        }
        return Arrays.stream(raw.split(SEPARATOR)).map(String::trim).filter(s -> !s.isEmpty()).toList();
    }

    private Connection open() throws SQLException {
        return DriverManager.getConnection(jdbcUrl, user, password);
    }
}
