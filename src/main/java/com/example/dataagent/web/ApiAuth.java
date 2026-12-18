package com.example.dataagent.web;

/**
 * 简单的 Bearer Token 鉴权。
 *
 * <p>为什么不用 Spring Security：这里只有一个接口，
 * 引入整套安全框架只会让依赖和配置变复杂，鉴权本身并不复杂。
 *
 * <p>Token 来自环境变量，缺省时服务拒绝启动，而不是以「不鉴权」的方式运行。
 */
public class ApiAuth {

    private static final String HEADER = "Authorization";
    private static final String PREFIX = "Bearer ";

    private final String token;

    public ApiAuth(String token) {
        if (token == null || token.isBlank()) {
            throw new IllegalStateException("缺少 API_TOKEN，拒绝以无鉴权方式启动");
        }
        this.token = token;
    }

    /**
     * 校验请求头。
     *
     * @param header Authorization 头
     * @return 是否允许
     */
    public boolean isAuthorized(String header) {
        if (header == null || !header.startsWith(PREFIX)) {
            return false;
        }
        String presented = header.substring(PREFIX.length());
        // 定长比较，避免按字符提前返回泄露信息。
        return java.security.MessageDigest.isEqual(
                presented.getBytes(java.nio.charset.StandardCharsets.UTF_8),
                token.getBytes(java.nio.charset.StandardCharsets.UTF_8));
    }
}
