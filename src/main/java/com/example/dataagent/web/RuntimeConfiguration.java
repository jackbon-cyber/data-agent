package com.example.dataagent.web;

import com.example.dataagent.generate.QueryLimits;
import java.nio.file.Path;
import java.util.Map;

/**
 * 一次运行的配置：全部来自环境变量，启动时一次性校验。
 *
 * <p>为什么集中到一处：文档里写了十个变量，代码里只读三个，
 * 其余的被静默忽略；用户以为配了限流和审计目录，其实什么都没生效。
 *
 * <p>为什么非法值要启动即失败：静默退回默认值会让「配置生效了吗」
 * 变成一个只能靠线上现象反推的问题。
 *
 * @param queryLimits 查询超时与最大行数
 * @param rateLimitPerMinute 每租户每分钟请求上限
 * @param auditLogDirectory 审计日志目录
 * @param databasePoolSize 数据库连接池上限
 * @param maxRequestBytes 请求体最大字节数
 * @param shutdownGraceSeconds 停机时等待在途请求的秒数
 * @param ontologyFile 本体 JSON 文件；null 表示只用内置演示本体
 * @param rateLimitBackend 限流计数后端：{@code memory} 或 {@code redis}
 * @param redisUrl 共享限流存储地址；选了 redis 时必填
 * @param redisTimeoutMillis 共享限流存储的连接与读写超时
 * @param auditLogRetentionDays 审计日志留存天数
 * @param tracingSampleRate 追踪采样率 0..1
 */
public record RuntimeConfiguration(
        QueryLimits queryLimits,
        int rateLimitPerMinute,
        Path auditLogDirectory,
        int databasePoolSize,
        int maxRequestBytes,
        int shutdownGraceSeconds,
        Path ontologyFile,
        String rateLimitBackend,
        String redisUrl,
        int redisTimeoutMillis,
        int auditLogRetentionDays,
        double tracingSampleRate) {

    /** 内存限流后端的名字。 */
    public static final String BACKEND_MEMORY = "memory";

    /** 共享（Redis）限流后端的名字。 */
    public static final String BACKEND_REDIS = "redis";

    /** 默认限流后端。 */
    public static final String DEFAULT_RATE_LIMIT_BACKEND = BACKEND_MEMORY;

    /** 默认共享存储超时：限流不该比请求本身等得更久。 */
    public static final int DEFAULT_REDIS_TIMEOUT_MILLIS = 200;

    /** 默认追踪采样率：全采，便于小流量部署直接排障。 */
    public static final double DEFAULT_TRACING_SAMPLE_RATE = 1.0;

    /** 默认每分钟请求上限。 */
    public static final int DEFAULT_RATE_LIMIT_PER_MINUTE = 60;

    /** 默认审计目录。 */
    public static final String DEFAULT_AUDIT_LOG_DIR = "target/audit";

    /** 默认连接池上限。 */
    public static final int DEFAULT_DB_POOL_SIZE = 10;

    /** 默认请求体上限：1 MiB。提问与过滤条件不需要更多。 */
    public static final int DEFAULT_MAX_REQUEST_BYTES = 1_048_576;

    /** 默认停机宽限期。 */
    public static final int DEFAULT_SHUTDOWN_GRACE_SECONDS = 20;

    public static final String ENV_RATE_LIMIT = "RATE_LIMIT_PER_MINUTE";
    public static final String ENV_AUDIT_LOG_DIR = "AUDIT_LOG_DIR";
    public static final String ENV_DB_POOL_SIZE = "DB_POOL_SIZE";
    public static final String ENV_MAX_REQUEST_BYTES = "MAX_REQUEST_BYTES";
    public static final String ENV_SHUTDOWN_GRACE_SECONDS = "SHUTDOWN_GRACE_SECONDS";
    public static final String ENV_ONTOLOGY_FILE = "ONTOLOGY_FILE";
    public static final String ENV_RATE_LIMIT_BACKEND = "RATE_LIMIT_BACKEND";
    public static final String ENV_REDIS_URL = "REDIS_URL";
    public static final String ENV_REDIS_TIMEOUT_MILLIS = "REDIS_TIMEOUT_MILLIS";
    public static final String ENV_AUDIT_LOG_RETENTION_DAYS = "AUDIT_LOG_RETENTION_DAYS";
    public static final String ENV_TRACING_SAMPLE_RATE = "TRACING_SAMPLE_RATE";

    public RuntimeConfiguration {
        if (queryLimits == null) {
            throw new IllegalArgumentException("查询上限不能为空");
        }
        requirePositive(rateLimitPerMinute, ENV_RATE_LIMIT);
        requirePositive(databasePoolSize, ENV_DB_POOL_SIZE);
        requirePositive(maxRequestBytes, ENV_MAX_REQUEST_BYTES);
        if (shutdownGraceSeconds < 0) {
            throw new IllegalArgumentException(ENV_SHUTDOWN_GRACE_SECONDS + " 不能为负数，实际：" + shutdownGraceSeconds);
        }
        if (auditLogDirectory == null) {
            throw new IllegalArgumentException(ENV_AUDIT_LOG_DIR + " 不能为空");
        }
        requirePositive(redisTimeoutMillis, ENV_REDIS_TIMEOUT_MILLIS);
        requirePositive(auditLogRetentionDays, ENV_AUDIT_LOG_RETENTION_DAYS);
        if (tracingSampleRate < 0.0 || tracingSampleRate > 1.0) {
            throw new IllegalArgumentException(
                    ENV_TRACING_SAMPLE_RATE + " 必须在 0 与 1 之间，实际：" + tracingSampleRate);
        }
        if (!BACKEND_MEMORY.equals(rateLimitBackend) && !BACKEND_REDIS.equals(rateLimitBackend)) {
            throw new IllegalArgumentException(
                    ENV_RATE_LIMIT_BACKEND + " 只能是 " + BACKEND_MEMORY + " 或 " + BACKEND_REDIS
                            + "，实际：" + rateLimitBackend);
        }
        if (BACKEND_REDIS.equals(rateLimitBackend) && (redisUrl == null || redisUrl.isBlank())) {
            // 选了共享后端却没地址：静默回落到内存就等于让「跨实例共享」变成一句空话。
            throw new IllegalArgumentException(
                    "选择了 " + BACKEND_REDIS + " 限流后端，但缺少 " + ENV_REDIS_URL);
        }
    }

    private static void requirePositive(int value, String name) {
        if (value <= 0) {
            throw new IllegalArgumentException("环境变量 " + name + " 必须为正数，实际：" + value);
        }
    }

    /**
     * 全部取默认值。
     *
     * @return 配置
     */
    public static RuntimeConfiguration defaults() {
        return from(Map.of());
    }

    /**
     * 从环境变量读取。
     *
     * @return 配置
     */
    public static RuntimeConfiguration fromEnvironment() {
        return from(System.getenv());
    }

    /**
     * 从给定的键值集合读取，便于测试注入。
     *
     * @param environment 环境变量
     * @return 配置
     */
    public static RuntimeConfiguration from(Map<String, String> environment) {
        return new RuntimeConfiguration(
                QueryLimits.from(environment),
                parseInt(environment, ENV_RATE_LIMIT, DEFAULT_RATE_LIMIT_PER_MINUTE),
                Path.of(text(environment, ENV_AUDIT_LOG_DIR, DEFAULT_AUDIT_LOG_DIR)),
                parseInt(environment, ENV_DB_POOL_SIZE, DEFAULT_DB_POOL_SIZE),
                parseInt(environment, ENV_MAX_REQUEST_BYTES, DEFAULT_MAX_REQUEST_BYTES),
                parseInt(environment, ENV_SHUTDOWN_GRACE_SECONDS, DEFAULT_SHUTDOWN_GRACE_SECONDS),
                toPath(optionalText(environment, ENV_ONTOLOGY_FILE)),
                text(environment, ENV_RATE_LIMIT_BACKEND, DEFAULT_RATE_LIMIT_BACKEND),
                optionalText(environment, ENV_REDIS_URL),
                parseInt(environment, ENV_REDIS_TIMEOUT_MILLIS, DEFAULT_REDIS_TIMEOUT_MILLIS),
                parseInt(environment, ENV_AUDIT_LOG_RETENTION_DAYS, AuditLog.DEFAULT_RETENTION_DAYS),
                parseDouble(environment, ENV_TRACING_SAMPLE_RATE, DEFAULT_TRACING_SAMPLE_RATE));
    }

    /**
     * 是否使用共享限流后端。
     *
     * @return 配置为 redis 时为 true
     */
    public boolean sharedRateLimit() {
        return BACKEND_REDIS.equals(rateLimitBackend);
    }

    private static String optionalText(Map<String, String> environment, String name) {
        String raw = environment.get(name);
        return raw == null || raw.isBlank() ? null : raw.trim();
    }

    private static Path toPath(String raw) {
        return raw == null ? null : Path.of(raw);
    }

    private static double parseDouble(Map<String, String> environment, String name, double defaultValue) {
        String raw = environment.get(name);
        if (raw == null || raw.isBlank()) {
            return defaultValue;
        }
        try {
            return Double.parseDouble(raw.trim());
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException("环境变量 " + name + " 必须是数字，实际：" + raw);
        }
    }

    private static String text(Map<String, String> environment, String name, String defaultValue) {
        String raw = environment.get(name);
        if (raw == null || raw.isBlank()) {
            return defaultValue;
        }
        return raw.trim();
    }

    private static int parseInt(Map<String, String> environment, String name, int defaultValue) {
        String raw = environment.get(name);
        if (raw == null || raw.isBlank()) {
            return defaultValue;
        }
        try {
            return Integer.parseInt(raw.trim());
        } catch (NumberFormatException e) {
            // 消息必须含变量名，否则运维不知道是哪个配错了。
            throw new IllegalArgumentException("环境变量 " + name + " 必须是整数，实际：" + raw);
        }
    }
}
