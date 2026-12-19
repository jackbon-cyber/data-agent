package com.example.dataagent.web;

import java.util.UUID;
import java.util.regex.Pattern;

/**
 * 请求标识。
 *
 * <p>为什么允许调用方传入：跨服务排查时需要用同一个 ID 把日志串起来。
 * 为什么要校验：请求头是不可信输入，直接回写会污染日志（换行注入等）。
 */
public final class RequestId {

    /** 响应头名。 */
    public static final String HEADER = "X-Request-Id";

    /** 只允许安全字符，长度有界。 */
    private static final Pattern SAFE = Pattern.compile("[A-Za-z0-9._-]{8,64}");

    private RequestId() {
    }

    /**
     * 复用调用方的合法 ID，否则生成一个。
     *
     * @param candidate 请求头里的值，可空
     * @return 请求 ID
     */
    public static String fromOrCreate(String candidate) {
        if (candidate != null && SAFE.matcher(candidate).matches()) {
            return candidate;
        }
        return UUID.randomUUID().toString();
    }
}
