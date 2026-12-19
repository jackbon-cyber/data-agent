package com.example.dataagent.generate;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.Map;
import org.junit.jupiter.api.Test;

/**
 * 资源上限必须来自配置且有合理默认值。
 *
 * <p>为什么这些值不能硬编码在业务代码里：不同部署的库量与 SLA 不同，
 * 写死会让调参必须改代码、重新发版。
 */
class QueryLimitsTest {

    @Test
    void defaultsAreSane() {
        QueryLimits limits = QueryLimits.from(Map.of());
        assertEquals(QueryLimits.DEFAULT_TIMEOUT_SECONDS, limits.queryTimeoutSeconds());
        assertEquals(QueryLimits.DEFAULT_MAX_ROWS, limits.maxRows());
    }

    @Test
    void readsOverridesFromEnvironmentMap() {
        QueryLimits limits = QueryLimits.from(Map.of("QUERY_TIMEOUT_SECONDS", "5", "QUERY_MAX_ROWS", "50"));
        assertEquals(5, limits.queryTimeoutSeconds());
        assertEquals(50, limits.maxRows());
    }

    @Test
    void rejectsNonPositiveTimeout() {
        assertThrows(IllegalArgumentException.class, () -> QueryLimits.of(0, 10));
        assertThrows(IllegalArgumentException.class, () -> QueryLimits.of(-1, 10));
    }

    @Test
    void rejectsNonPositiveMaxRows() {
        assertThrows(IllegalArgumentException.class, () -> QueryLimits.of(10, 0));
    }

    @Test
    void rejectsNonNumericEnvironmentValue() {
        // 配置写错时应当启动即失败，而不是悄悄退回默认值。
        assertThrows(IllegalArgumentException.class,
                () -> QueryLimits.from(Map.of("QUERY_MAX_ROWS", "many")));
    }
}
