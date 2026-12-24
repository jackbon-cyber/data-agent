package com.example.dataagent.web;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;
import java.util.Map;
import org.junit.jupiter.api.Test;

/**
 * 文档里宣称支持的变量必须在代码里真的被读到。
 *
 * <p>为什么逐项断言：曾经的情况是文档写了十个变量、代码只读三个，
 * 配了限流与审计目录却毫无效果，且没有任何报错。
 */
class RuntimeConfigurationTest {

    @Test
    void defaultsMatchDocumentation() {
        RuntimeConfiguration configuration = RuntimeConfiguration.defaults();
        assertEquals(30, configuration.queryLimits().queryTimeoutSeconds());
        assertEquals(1000, configuration.queryLimits().maxRows());
        assertEquals(60, configuration.rateLimitPerMinute());
        assertEquals(Path.of("target/audit"), configuration.auditLogDirectory());
        assertEquals(10, configuration.databasePoolSize());
        assertEquals(1_048_576, configuration.maxRequestBytes());
        assertEquals(20, configuration.shutdownGraceSeconds());
    }

    @Test
    void everyDocumentedVariableIsHonoured() {
        RuntimeConfiguration configuration = RuntimeConfiguration.from(Map.of(
                "QUERY_TIMEOUT_SECONDS", "5",
                "QUERY_MAX_ROWS", "50",
                "RATE_LIMIT_PER_MINUTE", "7",
                "AUDIT_LOG_DIR", "logs/audit",
                "DB_POOL_SIZE", "4",
                "MAX_REQUEST_BYTES", "2048",
                "SHUTDOWN_GRACE_SECONDS", "3"));

        assertEquals(5, configuration.queryLimits().queryTimeoutSeconds());
        assertEquals(50, configuration.queryLimits().maxRows());
        assertEquals(7, configuration.rateLimitPerMinute());
        assertEquals(Path.of("logs/audit"), configuration.auditLogDirectory());
        assertEquals(4, configuration.databasePoolSize());
        assertEquals(2048, configuration.maxRequestBytes());
        assertEquals(3, configuration.shutdownGraceSeconds());
    }

    @Test
    void blankValuesFallBackToDefaults() {
        // 空字符串在容器编排里很常见（未设置的变量被展开成空）。
        RuntimeConfiguration configuration = RuntimeConfiguration.from(Map.of(
                "RATE_LIMIT_PER_MINUTE", "  ",
                "AUDIT_LOG_DIR", ""));
        assertEquals(60, configuration.rateLimitPerMinute());
        assertEquals(Path.of("target/audit"), configuration.auditLogDirectory());
    }

    @Test
    void zeroIsRejectedWithVariableName() {
        IllegalArgumentException error = assertThrows(IllegalArgumentException.class,
                () -> RuntimeConfiguration.from(Map.of("RATE_LIMIT_PER_MINUTE", "0")));
        assertTrue(error.getMessage().contains("RATE_LIMIT_PER_MINUTE"), error.getMessage());
    }

    @Test
    void negativeIsRejectedWithVariableName() {
        IllegalArgumentException error = assertThrows(IllegalArgumentException.class,
                () -> RuntimeConfiguration.from(Map.of("DB_POOL_SIZE", "-1")));
        assertTrue(error.getMessage().contains("DB_POOL_SIZE"), error.getMessage());
    }

    @Test
    void nonNumericIsRejectedWithVariableName() {
        IllegalArgumentException error = assertThrows(IllegalArgumentException.class,
                () -> RuntimeConfiguration.from(Map.of("MAX_REQUEST_BYTES", "big")));
        assertTrue(error.getMessage().contains("MAX_REQUEST_BYTES"), error.getMessage());
        assertTrue(error.getMessage().contains("big"), error.getMessage());
    }

    @Test
    void zeroShutdownGraceIsAllowed() {
        // 0 表示不等待，是合法的（测试与快速重启需要它）。
        assertEquals(0, RuntimeConfiguration.from(Map.of("SHUTDOWN_GRACE_SECONDS", "0"))
                .shutdownGraceSeconds());
    }

    @Test
    void negativeShutdownGraceIsRejected() {
        assertThrows(IllegalArgumentException.class,
                () -> RuntimeConfiguration.from(Map.of("SHUTDOWN_GRACE_SECONDS", "-5")));
    }

    @Test
    void sharedRateLimitVariablesAreHonoured() {
        RuntimeConfiguration configuration = RuntimeConfiguration.from(Map.of(
                "RATE_LIMIT_BACKEND", "redis",
                "REDIS_URL", "redis://localhost:6379",
                "REDIS_TIMEOUT_MILLIS", "500",
                "AUDIT_LOG_RETENTION_DAYS", "7",
                "TRACING_SAMPLE_RATE", "0.25"));

        assertTrue(configuration.sharedRateLimit());
        assertEquals("redis://localhost:6379", configuration.redisUrl());
        assertEquals(500, configuration.redisTimeoutMillis());
        assertEquals(7, configuration.auditLogRetentionDays());
        assertEquals(0.25, configuration.tracingSampleRate());
    }

    @Test
    void defaultsKeepPreviousBehaviour() {
        RuntimeConfiguration configuration = RuntimeConfiguration.defaults();
        assertEquals("memory", configuration.rateLimitBackend());
        assertFalse(configuration.sharedRateLimit(), "默认必须是单实例内存实现，行为与之前一致");
        assertEquals(AuditLog.DEFAULT_RETENTION_DAYS, configuration.auditLogRetentionDays());
        assertEquals(1.0, configuration.tracingSampleRate());
    }

    @Test
    void redisBackendWithoutUrlIsRejected() {
        IllegalArgumentException error = assertThrows(IllegalArgumentException.class,
                () -> RuntimeConfiguration.from(Map.of("RATE_LIMIT_BACKEND", "redis")));
        assertTrue(error.getMessage().contains("REDIS_URL"), error.getMessage());
    }

    @Test
    void unknownBackendIsRejected() {
        IllegalArgumentException error = assertThrows(IllegalArgumentException.class,
                () -> RuntimeConfiguration.from(Map.of("RATE_LIMIT_BACKEND", "memcached")));
        assertTrue(error.getMessage().contains("RATE_LIMIT_BACKEND"), error.getMessage());
    }

    @Test
    void zeroRetentionIsRejected() {
        IllegalArgumentException error = assertThrows(IllegalArgumentException.class,
                () -> RuntimeConfiguration.from(Map.of("AUDIT_LOG_RETENTION_DAYS", "0")));
        assertTrue(error.getMessage().contains("AUDIT_LOG_RETENTION_DAYS"), error.getMessage());
    }

    @Test
    void sampleRateOutOfRangeIsRejected() {
        assertTrue(assertThrows(IllegalArgumentException.class,
                () -> RuntimeConfiguration.from(Map.of("TRACING_SAMPLE_RATE", "1.5")))
                .getMessage().contains("TRACING_SAMPLE_RATE"));
        assertTrue(assertThrows(IllegalArgumentException.class,
                () -> RuntimeConfiguration.from(Map.of("TRACING_SAMPLE_RATE", "-0.1")))
                .getMessage().contains("TRACING_SAMPLE_RATE"));
    }

    @Test
    void sampleRateBoundariesAreAllowed() {
        assertEquals(0.0, RuntimeConfiguration.from(Map.of("TRACING_SAMPLE_RATE", "0")).tracingSampleRate());
        assertEquals(1.0, RuntimeConfiguration.from(Map.of("TRACING_SAMPLE_RATE", "1")).tracingSampleRate());
    }
}
