package com.example.dataagent.web.ratelimit;

/**
 * 限流计数的存储。
 *
 * <p>为什么抽成接口：单实例内存计数在多实例部署时会让额度按实例数翻倍，
 * 限流在最需要它的横向扩容场景下失效。把计数放到可替换的存储上，
 * 共享部署时用同一份计数，单实例与测试仍可零依赖运行。
 */
public interface RateLimitStore {

    /**
     * 一次计数结果。
     *
     * @param allowed 是否放行
     * @param remaining 本窗口剩余额度
     * @param retryAfterMillis 被拒绝时建议的重试等待毫秒数
     */
    record Decision(boolean allowed, long remaining, long retryAfterMillis) {

        /** 放行。 */
        public static Decision allow(long remaining) {
            return new Decision(true, remaining, 0L);
        }

        /** 拒绝，并给出等待时间。 */
        public static Decision reject(long retryAfterMillis) {
            return new Decision(false, 0L, Math.max(1L, retryAfterMillis));
        }
    }

    /**
     * 记一次请求并判断是否放行。
     *
     * <p>为什么窗口起点由调用方传入：所有实例必须算出同一个窗口键，
     * 否则各实例的窗口错开，共享计数也拼不回一份额度。
     *
     * @param key 主体（租户）
     * @param windowStartMillis 当前窗口起点（毫秒）
     * @param windowMillis 窗口长度（毫秒）
     * @param limit 窗口内允许的请求数
     * @return 计数结果
     */
    Decision hit(String key, long windowStartMillis, long windowMillis, int limit);
}
