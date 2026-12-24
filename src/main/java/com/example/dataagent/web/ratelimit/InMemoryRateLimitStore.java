package com.example.dataagent.web.ratelimit;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 进程内限流计数：固定窗口。
 *
 * <p>只适用于单实例与测试。多实例部署必须换成共享存储，
 * 否则每个实例各有一份额度，实际额度是「配置值 × 实例数」。
 *
 * <p>窗口起点由时间计算而非「首次请求时间」：这样同一时刻不同实例
 * 得到的是同一个窗口，换存储时分片不会错位。
 */
public class InMemoryRateLimitStore implements RateLimitStore {

    private final Map<String, Window> windows = new ConcurrentHashMap<>();

    @Override
    public Decision hit(String key, long windowStartMillis, long windowMillis, int limit) {
        String bucketKey = (key == null ? "anonymous" : key) + '@' + windowStartMillis;
        Window window = windows.computeIfAbsent(bucketKey, ignored -> new Window());
        int used = window.increment();
        if (used > limit) {
            // 等待到本窗口结束：窗口是固定的，结束时间已知。
            long retryAfter = windowStartMillis + windowMillis - System.currentTimeMillis();
            return Decision.reject(retryAfter);
        }
        return Decision.allow(limit - used);
    }

    /**
     * 当前保留的窗口数，用于证明旧窗口不会无限堆积。
     *
     * @return 窗口条目数
     */
    public int windowCount() {
        return windows.size();
    }

    /**
     * 清理不是当前窗口的条目。
     *
     * <p>为什么需要：键里带窗口起点，不清理就会随运行时间无限增长，
     * 这本身就是一次内存泄漏。
     *
     * @param currentWindowStartMillis 当前窗口起点
     */
    public void evictOtherWindows(long currentWindowStartMillis) {
        String suffix = "@" + currentWindowStartMillis;
        windows.keySet().removeIf(key -> !key.endsWith(suffix));
    }

    /** 一个窗口内的计数。 */
    private static final class Window {
        private int used;

        private synchronized int increment() {
            return ++used;
        }
    }
}
