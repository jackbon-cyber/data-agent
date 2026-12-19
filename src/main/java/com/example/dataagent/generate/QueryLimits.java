package com.example.dataagent.generate;

import java.util.Map;

/**
 * 查询的资源上限：超时与最大行数。
 *
 * <p>为什么必须来自配置：不同部署的数据量与 SLA 不同，写死会让调参变成改代码。
 * 为什么非法值要启动即失败：静默退回默认值会让人以为配置生效了。
 *
 * @param queryTimeoutSeconds 单条查询的超时秒数，必须为正
 * @param maxRows 单条查询最多返回的行数，必须为正
 */
public record QueryLimits(int queryTimeoutSeconds, int maxRows) {

    /** 默认超时：30 秒。 */
    public static final int DEFAULT_TIMEOUT_SECONDS = 30;

    /** 默认最大行数：1000。 */
    public static final int DEFAULT_MAX_ROWS = 1000;

    public static final String ENV_TIMEOUT = "QUERY_TIMEOUT_SECONDS";
    public static final String ENV_MAX_ROWS = "QUERY_MAX_ROWS";

    public QueryLimits {
        if (queryTimeoutSeconds <= 0) {
            throw new IllegalArgumentException("查询超时必须为正数，实际：" + queryTimeoutSeconds);
        }
        if (maxRows <= 0) {
            throw new IllegalArgumentException("最大行数必须为正数，实际：" + maxRows);
        }
    }

    /**
     * 构造一个上限。
     *
     * @param queryTimeoutSeconds 超时秒数
     * @param maxRows 最大行数
     * @return 上限
     */
    public static QueryLimits of(int queryTimeoutSeconds, int maxRows) {
        return new QueryLimits(queryTimeoutSeconds, maxRows);
    }

    /**
     * 从环境变量读取。
     *
     * @return 上限
     */
    public static QueryLimits fromEnvironment() {
        return from(System.getenv());
    }

    /**
     * 从给定的键值集合读取，便于测试注入。
     *
     * @param environment 环境变量
     * @return 上限
     */
    public static QueryLimits from(Map<String, String> environment) {
        int timeout = parseInt(environment.get(ENV_TIMEOUT), DEFAULT_TIMEOUT_SECONDS, ENV_TIMEOUT);
        int maxRows = parseInt(environment.get(ENV_MAX_ROWS), DEFAULT_MAX_ROWS, ENV_MAX_ROWS);
        return new QueryLimits(timeout, maxRows);
    }

    private static int parseInt(String raw, int defaultValue, String name) {
        if (raw == null || raw.isBlank()) {
            return defaultValue;
        }
        try {
            return Integer.parseInt(raw.trim());
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException("环境变量 " + name + " 必须是整数，实际：" + raw);
        }
    }
}
