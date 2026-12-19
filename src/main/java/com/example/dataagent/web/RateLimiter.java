package com.example.dataagent.web;

import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 按主体（租户）的令牌桶限流。
 *
 * <p>为什么按租户而不是全局：一个租户的突发不该耗尽另一个租户的额度。
 * 为什么放在应用内：单条慢 SQL 也会占资源，网关限流防不住。
 */
public class RateLimiter {

    private final int permitsPerMinute;
    private final Map<String, Bucket> buckets = new ConcurrentHashMap<>();
    private final long windowMillis = 60_000L;

    public RateLimiter(int permitsPerMinute) {
        if (permitsPerMinute <= 0) {
            throw new IllegalArgumentException("限流额度必须为正数");
        }
        this.permitsPerMinute = permitsPerMinute;
    }

    /**
     * 尝试获取一个许可。
     *
     * @param key 主体
     * @return 允许时为空；拒绝时给出建议重试毫秒数
     */
    public Optional<Long> acquire(String key) {
        Bucket bucket = buckets.computeIfAbsent(key == null ? "anonymous" : key,
                ignored -> new Bucket(permitsPerMinute, windowMillis));
        return bucket.tryAcquire();
    }

    /** 固定窗口令牌桶：窗口内计数，过期重置。 */
    private static final class Bucket {
        private final int permits;
        private final long windowMillis;
        private long windowStart = System.currentTimeMillis();
        private int used;

        private Bucket(int permits, long windowMillis) {
            this.permits = permits;
            this.windowMillis = windowMillis;
        }

        synchronized Optional<Long> tryAcquire() {
            long now = System.currentTimeMillis();
            if (now - windowStart >= windowMillis) {
                windowStart = now;
                used = 0;
            }
            if (used < permits) {
                used++;
                return Optional.empty();
            }
            return Optional.of(Math.max(1L, windowMillis - (now - windowStart)));
        }
    }
}
