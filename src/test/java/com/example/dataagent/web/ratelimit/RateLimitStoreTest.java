package com.example.dataagent.web.ratelimit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.example.dataagent.web.Metrics;
import com.example.dataagent.web.RateLimiter;
import java.util.Optional;
import org.junit.jupiter.api.Test;

/**
 * 限流必须在多实例下共享额度，并在存储故障时 fail-open 且可观测。
 *
 * <p>为什么这些用例：单实例内存计数「看起来能用」，只有在两个实例
 * 同时扣一份额度时才暴露「额度按实例翻倍」。
 */
class RateLimitStoreTest {

    private static final long WINDOW = 60_000L;

    @Test
    void memoryStoreCountsWithinOneWindow() {
        InMemoryRateLimitStore store = new InMemoryRateLimitStore();
        long windowStart = 1_000_000L;
        assertTrue(store.hit("acme", windowStart, WINDOW, 2).allowed());
        assertTrue(store.hit("acme", windowStart, WINDOW, 2).allowed());
        RateLimitStore.Decision third = store.hit("acme", windowStart, WINDOW, 2);
        assertFalse(third.allowed(), "第三次必须被拒绝");
        assertTrue(third.retryAfterMillis() > 0);
    }

    @Test
    void separateTenantsHaveSeparateQuota() {
        InMemoryRateLimitStore store = new InMemoryRateLimitStore();
        long windowStart = 1_000_000L;
        store.hit("acme", windowStart, WINDOW, 1);
        assertFalse(store.hit("acme", windowStart, WINDOW, 1).allowed());
        assertTrue(store.hit("globex", windowStart, WINDOW, 1).allowed());
    }

    @Test
    void nextWindowRestoresQuota() {
        InMemoryRateLimitStore store = new InMemoryRateLimitStore();
        store.hit("acme", 0L, WINDOW, 1);
        assertFalse(store.hit("acme", 0L, WINDOW, 1).allowed());
        assertTrue(store.hit("acme", WINDOW, WINDOW, 1).allowed(), "新窗口应恢复额度");
    }

    @Test
    void twoInstancesSharingOneStoreDoNotDoubleTheQuota() {
        // 这是本条修复的核心：两个限流器 = 两个实例，共享一个存储。
        InMemoryRateLimitStore shared = new InMemoryRateLimitStore();
        Metrics metrics = new Metrics();
        RateLimiter instanceA = new RateLimiter(3, shared, metrics);
        RateLimiter instanceB = new RateLimiter(3, shared, metrics);

        instanceA.acquire("acme");
        instanceA.acquire("acme");
        instanceB.acquire("acme");
        Optional<Long> fourth = instanceB.acquire("acme");
        assertTrue(fourth.isPresent(), "合计第四次必须被拒绝，而不是每个实例各允许三次");
    }

    @Test
    void storeFailureFailsOpenAndIsCounted() {
        RateLimitStore broken = (key, windowStart, windowMillis, limit) -> {
            throw new IllegalStateException("redis 挂了");
        };
        Metrics metrics = new Metrics();
        RateLimiter limiter = new RateLimiter(1, broken, metrics);

        Optional<Long> decision = limiter.acquire("acme");
        assertTrue(decision.isEmpty(), "存储故障时必须放行，而不是让整站不可用");
        assertEquals(1L, metrics.counterValue("dataagent_ratelimit_store_errors_total"),
                "放行必须可观测，不能静默失效");
    }

    @Test
    void oldWindowsAreEvicted() {
        InMemoryRateLimitStore store = new InMemoryRateLimitStore();
        store.hit("acme", 0L, WINDOW, 5);
        store.hit("acme", WINDOW, WINDOW, 5);
        assertEquals(2, store.windowCount());
        store.evictOtherWindows(WINDOW);
        assertEquals(1, store.windowCount(), "旧窗口必须被清理，否则就是内存泄漏");
    }
}
