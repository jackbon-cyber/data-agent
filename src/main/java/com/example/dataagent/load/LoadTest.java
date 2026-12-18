package com.example.dataagent.load;

import com.example.dataagent.demo.DemoData;
import com.example.dataagent.demo.DemoOntology;
import com.example.dataagent.generate.QueryExecutor;
import com.example.dataagent.semantic.SemanticRegistry;
import com.example.dataagent.verify.BlindReviewInput;
import com.example.dataagent.verify.IndependentReviewer;
import com.example.dataagent.web.AnalysisService;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * 并发压力测试。
 *
 * <p>为什么用固定线程池而不是无界：无界队列在高并发下会把内存吃光，
 * 测出来的「没报错」只是还没撑爆。
 *
 * <p>指标：吞吐、成功/失败数、p50/p95/p99 延迟。
 */
public final class LoadTest {

    private LoadTest() {
    }

    /**
     * 运行压测。
     *
     * @param args 可选：并发数、总请求数
     * @throws Exception 中断
     */
    public static void main(String[] args) throws Exception {
        int concurrency = args.length > 0 ? Integer.parseInt(args[0]) : 32;
        int total = args.length > 1 ? Integer.parseInt(args[1]) : 500;

        SemanticRegistry registry = DemoOntology.build();
        QueryExecutor executor = new QueryExecutor(DemoData.create());
        AnalysisService service = new AnalysisService(registry, executor, new IndependentReviewer(executor));

        ExecutorService pool = Executors.newFixedThreadPool(concurrency);
        CountDownLatch done = new CountDownLatch(total);
        AtomicInteger failed = new AtomicInteger();
        List<Long> latencies = Collections.synchronizedList(new ArrayList<>());

        long start = System.nanoTime();
        for (int i = 0; i < total; i++) {
            pool.submit(() -> {
                long begin = System.nanoTime();
                try {
                    service.analyze("有效点击率为什么下降", "有效点击率", "search_event", "category", List.of());
                } catch (RuntimeException e) {
                    failed.incrementAndGet();
                } finally {
                    latencies.add((System.nanoTime() - begin) / 1_000_000);
                    done.countDown();
                }
            });
        }
        boolean finished = done.await(5, TimeUnit.MINUTES);
        long elapsedMs = (System.nanoTime() - start) / 1_000_000;
        pool.shutdownNow();

        if (!finished) {
            System.out.println("未在 5 分钟内完成，存在阻塞。");
            return;
        }
        List<Long> sorted = new ArrayList<>(latencies);
        Collections.sort(sorted);
        System.out.printf("并发 %d，请求 %d：耗时 %d ms，吞吐 %.1f req/s，失败 %d%n",
                concurrency, total, elapsedMs, total * 1000.0 / Math.max(elapsedMs, 1), failed.get());
        System.out.printf("延迟 p50=%d ms  p95=%d ms  p99=%d ms  max=%d ms%n",
                percentile(sorted, 50), percentile(sorted, 95), percentile(sorted, 99),
                sorted.isEmpty() ? 0 : sorted.get(sorted.size() - 1));
    }

    private static long percentile(List<Long> sorted, int p) {
        if (sorted.isEmpty()) {
            return 0;
        }
        int index = (int) Math.ceil(sorted.size() * p / 100.0) - 1;
        return sorted.get(Math.max(0, Math.min(index, sorted.size() - 1)));
    }
}
