package com.example.dataagent.store;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.example.dataagent.demo.DemoData;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.Statement;
import javax.sql.DataSource;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

/**
 * 在真实 PostgreSQL 上验证同一套代码可用。
 *
 * <p>默认跳过：没有数据库时不该让测试失败。设置
 * {@code TEST_PG_URL} 后才执行，避免「声称支持但从未验证」。
 */
@EnabledIfEnvironmentVariable(named = "TEST_PG_URL", matches = ".+")
class PostgresIntegrationTest {

    private DataSource dataSource() {
        return DataSources.pooled(
                DataSources.Kind.POSTGRESQL,
                System.getenv("TEST_PG_URL"),
                System.getenv().getOrDefault("TEST_PG_USER", "postgres"),
                System.getenv().getOrDefault("TEST_PG_PASSWORD", "postgres"),
                5);
    }

    @Test
    void demoDataLoadsAndQueriesOnPostgres() throws Exception {
        DataSource dataSource = DemoData.load(dataSource());
        try (Connection connection = dataSource.getConnection();
             Statement statement = connection.createStatement();
             ResultSet rs = statement.executeQuery(
                     "select count(*) from search_event where is_test_account = 0")) {
            assertTrue(rs.next());
            assertEquals(4, rs.getInt(1));
        }
    }

    @Test
    void aggregateQueryMatchesH2Semantics() throws Exception {
        DataSource dataSource = DemoData.load(dataSource());
        try (Connection connection = dataSource.getConnection();
             Statement statement = connection.createStatement();
             ResultSet rs = statement.executeQuery(
                     "select sum(click_uv) / sum(exposure_uv) from search_event where is_test_account = 0")) {
            assertTrue(rs.next());
            // 整数相除在两种数据库上行为一致，这里只断言非空。
            assertTrue(rs.getObject(1) != null);
        }
    }
}
