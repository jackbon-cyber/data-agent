package com.example.dataagent.web;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.example.dataagent.gate.GateIssue;
import com.example.dataagent.verify.Verdict;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;

/**
 * 追踪上下文与指标。
 *
 * <p>为什么这些用例：追踪最容易出的错是「看起来有 ID 但其实每次都不一样」
 * 或「非法头直接 500」；指标最容易出的错是并发丢计数。
 */
class TraceAndMetricsTest {

    private static final String VALID = "00-4bf92f3577b34da6a3ce929d0e0e4736-00f067aa0ba902b7-01";

    @Test
    void validTraceparentIsReused() {
        TraceContext trace = TraceContext.fromHeaderOrNew(VALID, 1.0);
        assertEquals("4bf92f3577b34da6a3ce929d0e0e4736", trace.traceId());
        assertEquals("00f067aa0ba902b7", trace.spanId());
        assertTrue(trace.sampled());
    }

    @Test
    void invalidTraceparentIsIgnoredNotFatal() {
        for (String bad : new String[]{null, "", "garbage", "00-abc-def-01",
                "01-4bf92f3577b34da6a3ce929d0e0e4736-00f067aa0ba902b7-01",
                "00-" + "0".repeat(32) + "-00f067aa0ba902b7-01"}) {
            TraceContext trace = TraceContext.fromHeaderOrNew(bad, 1.0);
            assertNotNull(trace, "非法头必须被忽略并生成新上下文：" + bad);
            assertNotEquals("0".repeat(32), trace.traceId());
        }
    }

    @Test
    void headerRoundTrips() {
        TraceContext trace = TraceContext.fromHeaderOrNew(VALID, 1.0);
        assertEquals(VALID, trace.header());
    }

    @Test
    void parseRejectsNothingButValid() {
        assertNull(TraceContext.parse("00-nothex-" + "0".repeat(16) + "-01"));
        assertNotNull(TraceContext.parse(VALID));
    }

    @Test
    void spansAreRecordedOnlyWhenSampled() {
        TraceContext sampled = TraceContext.newRoot(1.0);
        sampled.startSpan("intent.resolve").end();
        assertEquals(1, sampled.spans().size());

        TraceContext unsampled = TraceContext.newRoot(0.0);
        unsampled.startSpan("intent.resolve").end();
        assertEquals(0, unsampled.spans().size(), "未采样时不记录 span，但 trace ID 仍传播");
        assertFalse(unsampled.traceId().isBlank());
    }

    @Test
    void metricsRenderPrometheusFormat() {
        Metrics metrics = new Metrics();
        metrics.requestFinished(200, 120L);
        metrics.gateBlocked(GateIssue.MISSING_REQUIRED_FILTER);
        metrics.reviewVerdict(Verdict.PARTIAL);
        metrics.rateLimited();
        String text = metrics.render();
        assertTrue(text.contains("dataagent_requests_total{status=\"200\"} 1"), text);
        assertTrue(text.contains("dataagent_gate_blocks_total{reason=\"MISSING_REQUIRED_FILTER\"} 1"), text);
        assertTrue(text.contains("dataagent_review_verdicts_total{verdict=\"PARTIAL\"} 1"), text);
        assertTrue(text.contains("dataagent_ratelimit_rejected_total 1"), text);
        assertTrue(text.contains("dataagent_request_duration_millis_count 1"), text);
    }

    @Test
    void metricsNeverContainBusinessData() {
        Metrics metrics = new Metrics();
        metrics.requestFinished(200, 1L);
        String text = metrics.render();
        assertFalse(text.contains("acme"), "指标不得包含租户名");
        assertFalse(text.contains("select"), "指标不得包含 SQL");
    }

    @Test
    void metricsAreConcurrencySafe() throws Exception {
        Metrics metrics = new Metrics();
        int threads = 8;
        int perThread = 500;
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        CountDownLatch start = new CountDownLatch(1);
        List<java.util.concurrent.Future<?>> futures = new ArrayList<>();
        for (int i = 0; i < threads; i++) {
            futures.add(pool.submit(() -> {
                start.await();
                for (int j = 0; j < perThread; j++) {
                    metrics.requestFinished(200, 1L);
                }
                return null;
            }));
        }
        start.countDown();
        for (var future : futures) {
            future.get(30, TimeUnit.SECONDS);
        }
        pool.shutdown();
        assertEquals((long) threads * perThread,
                metrics.counterValue("dataagent_requests_total{status=\"200\"}"),
                "并发下不得丢计数");
    }
}
