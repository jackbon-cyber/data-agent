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
 */
public record RuntimeConfiguration(
        QueryLimits queryLimits,
        int rateLimitPerMinute,
        Path auditLogDirectory,
        int databasePoolSize,
        int maxRequestBytes,
        int shutdownGraceSeconds,
        Path ontologyFile) {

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
                optionalPath(environment, ENV_ONTOLOGY_FILE));
    }

    private static Path optionalPath(Map<String, String> environment, String name) {
        String raw = environment.get(name);
        return raw == null || raw.isBlank() ? null : Path.of(raw.trim());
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
