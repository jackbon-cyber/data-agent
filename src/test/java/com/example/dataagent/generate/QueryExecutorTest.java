package com.example.dataagent.generate;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.example.dataagent.store.DataSources;
import java.sql.Connection;
import java.sql.Statement;
import javax.sql.DataSource;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * 执行器必须施加资源上限，并把截断作为可判定状态返回。
 *
 * <p>为什么截断要显式标记：被截断的结果看起来完全正常，
 * 不标记就会让结论建立在半份数据上。
 */
class QueryExecutorTest {

    private DataSource dataSource;

    @BeforeEach
    void setUp() throws Exception {
        dataSource = DataSources.inMemory("executor-test");
        try (Connection connection = dataSource.getConnection();
             Statement statement = connection.createStatement()) {
            statement.execute("create table if not exists numbers (n int)");
            statement.execute("delete from numbers");
            for (int i = 1; i <= 5; i++) {
                statement.execute("insert into numbers values (" + i + ")");
            }
        }
    }

    @Test
    void marksTruncationWhenOverLimit() {
        QueryExecutor executor = new QueryExecutor(dataSource, QueryLimits.of(10, 3));
        QueryResult result = executor.execute("select n from numbers order by n");
        assertEquals(3, result.rowCount());
        assertTrue(result.truncated());
    }

    @Test
    void noTruncationAtExactLimit() {
        // 恰好等于上限时不能误报截断，否则正常的满页结果会被判失败。
        QueryExecutor executor = new QueryExecutor(dataSource, QueryLimits.of(10, 5));
        QueryResult result = executor.execute("select n from numbers order by n");
        assertEquals(5, result.rowCount());
        assertFalse(result.truncated());
    }

    @Test
    void noTruncationUnderLimit() {
        QueryExecutor executor = new QueryExecutor(dataSource, QueryLimits.of(10, 100));
        assertFalse(executor.execute("select n from numbers").truncated());
    }

    @Test
    void timeoutIsReportedAsFailure() {
        // H2 的 queryTimeout 以秒为单位，这里用 1 秒对一个必然很慢的查询。
        QueryExecutor executor = new QueryExecutor(dataSource, QueryLimits.of(1, 1000));
        QueryResult result = executor.execute(
                "select count(*) from system_range(1, 1000000000) a, system_range(1, 50) b");
        assertTrue(result.failed());
        assertTrue(result.error() != null && !result.error().isBlank());
    }
}
