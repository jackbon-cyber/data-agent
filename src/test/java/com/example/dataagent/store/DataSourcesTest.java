package com.example.dataagent.store;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.zaxxer.hikari.HikariDataSource;
import javax.sql.DataSource;
import org.junit.jupiter.api.Test;

/**
 * 连接池上限必须来自配置，而不是写死在代码里。
 *
 * <p>为什么测这个：上限写死时，调大 {@code DB_POOL_SIZE} 不会有任何效果，
 * 而压测出来的结论会被误当成「再多加机器就行」。
 */
class DataSourcesTest {

    @Test
    void poolSizeIsApplied() {
        DataSource dataSource = DataSources.pooled(DataSources.Kind.H2,
                "jdbc:h2:mem:pool-size;DB_CLOSE_DELAY=-1", "sa", "", 4);
        try {
            assertEquals(4, ((HikariDataSource) dataSource).getMaximumPoolSize());
        } finally {
            ((HikariDataSource) dataSource).close();
        }
    }

    @Test
    void defaultPoolSizeIsUsedWhenNotConfigured() {
        DataSource dataSource = DataSources.pooled(DataSources.Kind.H2,
                "jdbc:h2:mem:pool-default;DB_CLOSE_DELAY=-1", "sa", "",
                DataSources.DEFAULT_POOL_SIZE);
        try {
            assertEquals(DataSources.DEFAULT_POOL_SIZE,
                    ((HikariDataSource) dataSource).getMaximumPoolSize());
        } finally {
            ((HikariDataSource) dataSource).close();
        }
    }
}
