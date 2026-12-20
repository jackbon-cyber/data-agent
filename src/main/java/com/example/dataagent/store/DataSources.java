package com.example.dataagent.store;

import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;
import java.util.Locale;
import javax.sql.DataSource;

/**
 * 数据源装配：同一套代码支持 H2、PostgreSQL、MySQL。
 *
 * <p>为什么默认是 H2 而不是直接连 Postgres：H2 可以零依赖启动，
 * 适合测试与演示。生产则必须换成真正的数据库，因为 H2 是为嵌入式
 * 与非高并发场景设计的，不是为多实例并发写入设计的。
 *
 * <p>为什么必须用连接池：每次请求新建连接在高并发下会让尾部延迟
 * 急剧恶化，压测中 p99 从 1.2 秒涨到 4.2 秒正是这个原因。
 */
public final class DataSources {

    /** 支持的数据库种类。 */
    public enum Kind {
        /** 内存或文件型，用于测试与演示。 */
        H2,
        /** 生产关系型数据库。 */
        POSTGRESQL,
        /** 生产关系型数据库。 */
        MYSQL
    }

    private DataSources() {
    }

    /**
     * 从环境变量装配数据源。
     *
     * <p>{@code DB_KIND} 决定类型，缺省为 H2。
     * H2 使用 {@code DB_URL}（缺省内存库）；
     * PostgreSQL / MySQL 使用 {@code DB_URL}、{@code DB_USER}、{@code DB_PASSWORD}。
     *
     * @return 带连接池的数据源
     */
    public static DataSource fromEnvironment() {
        return fromEnvironment(DEFAULT_POOL_SIZE);
    }

    /** 未配置池大小时的默认上限。 */
    public static final int DEFAULT_POOL_SIZE = 10;

    /**
     * 从环境变量装配数据源，连接池上限由调用方给定。
     *
     * <p>为什么池大小要能注入：它是运行配置的一部分，
     * 写死在这里会让 {@code DB_POOL_SIZE} 这类变量变成摆设。
     *
     * @param poolSize 连接池上限，必须为正
     * @return 带连接池的数据源
     */
    public static DataSource fromEnvironment(int poolSize) {
        Kind kind = Kind.valueOf(
                System.getenv().getOrDefault("DB_KIND", "H2").toUpperCase(Locale.ROOT));
        String url = System.getenv("DB_URL");
        String user = System.getenv().getOrDefault("DB_USER", kind == Kind.H2 ? "sa" : "");
        String password = System.getenv().getOrDefault("DB_PASSWORD", "");

        if (url == null || url.isBlank()) {
            // 没有显式配置时退回内存库，保证演示与测试可运行。
            url = "jdbc:h2:mem:dataagent;DB_CLOSE_DELAY=-1";
        }
        return pooled(kind, url, user, password, poolSize);
    }

    /** 各数据库种类的默认池上限。 */
    private static int defaultPoolSize() {
        return 10;
    }

    /**
     * 创建带连接池的数据源。
     *
     * @param kind 数据库种类
     * @param url JDBC URL
     * @param user 用户名
     * @param password 密码
     * @param poolSize 最大连接数
     * @return 数据源
     */
    public static DataSource pooled(Kind kind, String url, String user, String password, int poolSize) {
        HikariConfig config = new HikariConfig();
        config.setJdbcUrl(url);
        config.setUsername(user);
        config.setPassword(password);
        config.setMaximumPoolSize(poolSize);
        config.setMinimumIdle(2);
        config.setPoolName("data-agent-" + kind.name().toLowerCase(Locale.ROOT));
        config.setConnectionTimeout(10_000);
        // 只读分析场景：所有数据库一视同仁，包括嵌入式库。
        // 演示环境不该因为「是 H2」就失去只读保护。
        config.setReadOnly(true);
        return new HikariDataSource(config);
    }

    /**
     * 一个独立命名的内存 H2 数据源，供测试使用。
     *
     * <p>为什么每次都带名字：共享同一个内存库会让测试相互污染。
     *
     * @param name 数据库名
     * @return 数据源
     */
    public static DataSource inMemory(String name) {
        return pooled(Kind.H2, "jdbc:h2:mem:" + name + ";DB_CLOSE_DELAY=-1", "sa", "", 4);
    }

    /**
     * 根据 JDBC URL 推断数据库种类。
     *
     * @param url JDBC URL
     * @return 种类
     */
    public static Kind kindOf(String url) {
        String lower = url == null ? "" : url.toLowerCase(Locale.ROOT);
        if (lower.startsWith("jdbc:postgresql")) {
            return Kind.POSTGRESQL;
        }
        if (lower.startsWith("jdbc:mysql")) {
            return Kind.MYSQL;
        }
        return Kind.H2;
    }
}
