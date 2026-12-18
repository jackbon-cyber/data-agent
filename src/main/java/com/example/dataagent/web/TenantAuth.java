package com.example.dataagent.web;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 多租户令牌表。
 *
 * <p>为什么需要：单值令牌意味着所有人共用一个身份，
 * 无法知道是谁发起的分析，也无法单独吊销某个人。
 *
 * <p>为什么用常量时间比较：逐字符比较会因提前返回而泄露前缀信息。
 *
 * <p>令牌来源：环境变量 {@code API_TOKENS}，格式 {@code 租户:令牌,租户:令牌}。
 * 未配置时退回 {@code API_TOKEN}（单租户）。
 */
public class TenantAuth {

    /**
     * 一个租户身份。
     *
     * @param tenant 租户名
     * @param token 令牌
     */
    public record Identity(String tenant, String token) {
    }

    private final Map<String, String> tokenToTenant = new LinkedHashMap<>();

    /**
     * 从环境变量构造。
     *
     * @param spec 形如 {@code acme:token1,globex:token2}
     * @param fallback 单租户令牌，spec 为空时使用
     */
    public TenantAuth(String spec, String fallback) {
        if (spec != null && !spec.isBlank()) {
            for (String entry : spec.split(",")) {
                int colon = entry.indexOf(':');
                if (colon <= 0 || colon == entry.length() - 1) {
                    throw new IllegalStateException("API_TOKENS 格式应为 租户:令牌，实际：" + entry);
                }
                String tenant = entry.substring(0, colon).trim();
                String token = entry.substring(colon + 1).trim();
                tokenToTenant.put(token, tenant);
            }
        } else if (fallback != null && !fallback.isBlank()) {
            tokenToTenant.put(fallback, "default");
        }
        if (tokenToTenant.isEmpty()) {
            throw new IllegalStateException("没有任何令牌，拒绝启动");
        }
    }

    /**
     * 解析请求头。
     *
     * @param header Authorization 头
     * @return 身份；未授权时为空
     */
    public java.util.Optional<Identity> authenticate(String header) {
        if (header == null || !header.startsWith("Bearer ")) {
            return java.util.Optional.empty();
        }
        String presented = header.substring("Bearer ".length());
        for (Map.Entry<String, String> entry : tokenToTenant.entrySet()) {
            // 不能因为某个令牌前缀匹配就返回，必须完整比较。
            if (constantTimeEquals(presented, entry.getKey())) {
                return java.util.Optional.of(new Identity(entry.getValue(), entry.getKey()));
            }
        }
        return java.util.Optional.empty();
    }

    private boolean constantTimeEquals(String left, String right) {
        return java.security.MessageDigest.isEqual(
                left.getBytes(java.nio.charset.StandardCharsets.UTF_8),
                right.getBytes(java.nio.charset.StandardCharsets.UTF_8));
    }

    /**
     * 已配置的租户。
     *
     * @return 租户名
     */
    public java.util.Set<String> tenants() {
        return new java.util.LinkedHashSet<>(tokenToTenant.values());
    }
}
