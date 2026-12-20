package com.example.dataagent.web.ratelimit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.example.dataagent.web.Metrics;
import com.example.dataagent.web.RateLimiter;
import java.net.URI;
import java.util.Optional;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIf;

/**
 * 连真实 Redis 的限流验证。
 *
 * <p>为什么必须有这一层：自研 RESP 客户端和假服务器只覆盖了我以为需要的协议子集，
 * 真实 Redis 才会暴露过期语义、键命中等真正的差异。
 *
 * <p>没有 Redis 时自动跳过并说明原因，绝不让「没跑」看起来像「跑过了」。
 */
@EnabledIf("com.example.dataagent.web.ratelimit.RedisIntegrationTest#redisAvailable")
class RedisIntegrationTest {

    /** 测试用地址；可用环境变量覆盖。 */
    private static final URI REDIS_URI = URI.create(
            System.getenv().getOrDefault("REDIS_URL", "redis://127.0.0.1:6379"));

    private static RedisConnection probe;

    /**
     * 探测真实 Redis 是否可用。
     *
     * @return 可用时为 true
     */
    static boolean redisAvailable() {
        try {
            probe = RedisConnection.open(REDIS_URI, 500);
            probe.command("PING");
            return true;
        } catch (Exception unavailable) {
            System.out.println("跳过真实 Redis 集成测试：" + unavailable.getMessage());
            return false;
        }
    }

    @BeforeAll
    static void ensureConnected() throws Exception {
        if (probe == null) {
            probe = RedisConnection.open(REDIS_URI, 500);
        }
    }

    @AfterAll
    static void closeProbe() throws Exception {
        if (probe != null) {
            probe.close();
        }
    }

    /** 每次用一个独立的键前缀，避免与其他用例或上一轮残留互相影响。 */
    private static String uniqueKey() {
        return "test-" + java.util.UUID.randomUUID();
    }

    @Test
    void incrErrorAndExpireWorkAgainstRealRedis() throws Exception {
        String key = uniqueKey();
        try (RedisConnection connection = RedisConnection.open(REDIS_URI, 1000)) {
            assertEquals(1L, connection.commandAsLong("INCR", key));
            assertEquals(2L, connection.commandAsLong("INCR", key));
            // PEXPIRE 返回整数 1（设置成功），不是 "OK"：假服务器曾把这里糊成 OK。
            assertEquals(1L, connection.commandAsLong("PEXPIRE", key, "60000"));

            // 真实 Redis 才会真的设置过期：TTL 必须为正且不超过窗口。
            long ttl = connection.commandAsLong("PTTL", key);
            assertTrue(ttl > 0 && ttl <= 60_000, "过期必须真的被设置，实际 PTTL=" + ttl);
        }
    }

    @Test
    void twoInstancesSharingRealRedisDoNotDoubleTheQuota() throws Exception {
        // 两个限流器 = 两个实例，各自一条连接，共享同一个真实 Redis。
        Metrics metrics = new Metrics();
        RedisRateLimitStore storeA = new RedisRateLimitStore(() -> {
            try {
                return RedisConnection.open(REDIS_URI, 1000);
            } catch (Exception e) {
                throw new java.io.UncheckedIOException(new java.io.IOException(e));
            }
        });
        RedisRateLimitStore storeB = new RedisRateLimitStore(() -> {
            try {
                return RedisConnection.open(REDIS_URI, 1000);
            } catch (Exception e) {
                throw new java.io.UncheckedIOException(new java.io.IOException(e));
            }
        });
        RateLimiter instanceA = new RateLimiter(3, storeA, metrics);
        RateLimiter instanceB = new RateLimiter(3, storeB, metrics);
        String tenant = uniqueKey();

        assertTrue(instanceA.acquire(tenant).isEmpty());
        assertTrue(instanceA.acquire(tenant).isEmpty());
        assertTrue(instanceB.acquire(tenant).isEmpty());
        Optional<Long> fourth = instanceB.acquire(tenant);
        assertTrue(fourth.isPresent(), "合计第四次必须被拒绝：额度不能按实例翻倍");
        assertTrue(fourth.get() > 0, "必须给出重试等待时间");
    }

    @Test
    void windowKeyExpiresSoNextWindowRestoresQuota() throws Exception {
        RedisRateLimitStore store = new RedisRateLimitStore(() -> {
            try {
                return RedisConnection.open(REDIS_URI, 1000);
            } catch (Exception e) {
                throw new java.io.UncheckedIOException(new java.io.IOException(e));
            }
        });
        String tenant = uniqueKey();
        long windowStart = System.currentTimeMillis();

        assertTrue(store.hit(tenant, windowStart, 1000L, 1).allowed());
        assertFalse(store.hit(tenant, windowStart, 1000L, 1).allowed());
        // 新窗口 = 新键：即使旧键还没过期，额度也已恢复。
        assertTrue(store.hit(tenant, windowStart + 1000L, 1000L, 1).allowed());
    }
}
