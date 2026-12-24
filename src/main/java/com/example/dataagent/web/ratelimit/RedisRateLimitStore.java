package com.example.dataagent.web.ratelimit;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.URI;
import java.util.function.Supplier;

/**
 * 用 Redis 做跨实例共享的限流计数。
 *
 * <p>为什么用 INCR + PEXPIRE 而不是读改写：Redis 单线程执行命令，
 * INCR 本身是原子的；这正是不需要额外加锁就能让多个实例共享一份额度的原因。
 *
 * <p>为什么窗口键里带窗口起点：固定窗口的语义是「每个窗口一份额度」，
 * 键里带上起点，过期即自动换新窗口，无需额外清理逻辑。
 *
 * <p>为什么连接失败要能自愈：限流存储故障时外层会放行（fail-open），
 * 但如果连接坏了就永远不再尝试，故障恢复后限流也回不来。
 */
public class RedisRateLimitStore implements RateLimitStore {

    private final Supplier<RedisConnection> connectionFactory;
    private RedisConnection connection;

    /**
     * 构造。
     *
     * @param uri Redis 地址，如 {@code redis://localhost:6379}
     * @param timeoutMillis 连接与读写超时
     */
    public RedisRateLimitStore(URI uri, int timeoutMillis) {
        this(() -> {
            try {
                return RedisConnection.open(uri, timeoutMillis);
            } catch (IOException e) {
                throw new UncheckedIOException("连接 Redis 失败：" + uri, e);
            }
        });
    }

    /**
     * 构造，连接由外部提供（便于测试注入）。
     *
     * @param connectionFactory 连接工厂
     */
    public RedisRateLimitStore(Supplier<RedisConnection> connectionFactory) {
        this.connectionFactory = connectionFactory;
    }

    @Override
    public synchronized Decision hit(String key, long windowStartMillis, long windowMillis, int limit) {
        String redisKey = "dataagent:ratelimit:" + key + ':' + windowStartMillis;
        try {
            long used = connection().commandAsLong("INCR", redisKey);
            if (used == 1L) {
                // 只在第一次设置过期：每次都设会把窗口不断往后推，变成滑动窗口且永不过期。
                connection().command("PEXPIRE", redisKey, String.valueOf(windowMillis));
            }
            if (used > limit) {
                long retryAfter = windowStartMillis + windowMillis - System.currentTimeMillis();
                return Decision.reject(retryAfter);
            }
            return Decision.allow(limit - used);
        } catch (IOException | UncheckedIOException networkFailure) {
            // 连接可能已损坏：丢掉它，下次重连。异常继续抛给外层做 fail-open 决策。
            closeQuietly();
            throw new UncheckedIOException("Redis 限流命令失败",
                    networkFailure instanceof IOException io ? io
                            : new IOException(networkFailure.getMessage(), networkFailure));
        }
    }

    private RedisConnection connection() {
        if (connection == null) {
            connection = connectionFactory.get();
        }
        return connection;
    }

    private void closeQuietly() {
        if (connection != null) {
            try {
                connection.close();
            } catch (IOException ignored) {
                // 关闭失败无意义：连接已被丢弃。
            }
            connection = null;
        }
    }
}
