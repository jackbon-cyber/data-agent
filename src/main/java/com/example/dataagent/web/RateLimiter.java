package com.example.dataagent.web;

import com.example.dataagent.web.ratelimit.InMemoryRateLimitStore;
import com.example.dataagent.web.ratelimit.RateLimitStore;
import java.util.Optional;
/**
 * 按主体（租户）限流。
 *
 * <p>为什么按租户而不是全局：一个租户的突发不该耗尽另一个租户的额度。
 * 为什么放在应用内：单条慢 SQL 也会占资源，网关限流防不住。
 *
 * <p>为什么计数交给 {@link RateLimitStore}：内存计数在多实例部署时
 * 会让额度按实例数翻倍。存储可替换，共享部署时用同一份计数。
 */
public class RateLimiter {

    private final int permitsPerMinute;
    private final RateLimitStore store;
    private final Metrics metrics;
    private final long windowMillis = 60_000L;
    private volatile long lastEvictedWindow = -1L;

    public RateLimiter(int permitsPerMinute) {
        this(permitsPerMinute, new InMemoryRateLimitStore(), new Metrics());
    }

    /**
     * 构造。
     *
     * @param permitsPerMinute 每主体每分钟额度
     * @param store 计数存储
     * @param metrics 指标；可空
     */
    public RateLimiter(int permitsPerMinute, RateLimitStore store, Metrics metrics) {
        if (permitsPerMinute <= 0) {
            throw new IllegalArgumentException("限流额度必须为正数");
        }
        this.permitsPerMinute = permitsPerMinute;
        this.store = java.util.Objects.requireNonNull(store, "限流存储不能为空");
        this.metrics = metrics;
    }

    /**
     * 尝试获取一个许可。
     *
     * @param key 主体
     * @return 允许时为空；拒绝时给出建议重试毫秒数
     */
    public Optional<Long> acquire(String key) {
        long now = System.currentTimeMillis();
        // 窗口起点由时间计算：所有实例必须算出同一个窗口键，否则共享计数也拼不回一份额度。
        long windowStart = now - (now % windowMillis);
        evictStaleWindows(windowStart);
        try {
            RateLimitStore.Decision decision =
                    store.hit(key == null ? "anonymous" : key, windowStart, windowMillis, permitsPerMinute);
            return decision.allowed() ? Optional.empty() : Optional.of(decision.retryAfterMillis());
        } catch (RuntimeException storeFailure) {
            // fail-open：限流是保护措施，不是鉴权。存储故障时拒绝全部请求，
            // 等于让一个缓存故障升级成整站不可用。但必须计数，绝不能静默失效。
            System.err.println("限流存储不可用，本次放行：" + storeFailure.getMessage());
            if (metrics != null) {
                metrics.rateLimitStoreError();
            }
            return Optional.empty();
        }
    }

    /** 每主体每分钟额度。 */
    public int permitsPerMinute() {
        return permitsPerMinute;
    }

    /**
     * 每个窗口只清理一次旧窗口。
     *
     * <p>为什么必须清理：内存实现的键里带窗口起点，
     * 不清理就会随运行时间无限增长，这本身就是一次内存泄漏。
     * 为什么每个窗口只做一次：清理要遍历全部键，每个请求都做会变成热点。
     *
     * @param windowStart 当前窗口起点
     */
    private void evictStaleWindows(long windowStart) {
        if (!(store instanceof InMemoryRateLimitStore memory) || lastEvictedWindow == windowStart) {
            return;
        }
        lastEvictedWindow = windowStart;
        memory.evictOtherWindows(windowStart);
    }
}
