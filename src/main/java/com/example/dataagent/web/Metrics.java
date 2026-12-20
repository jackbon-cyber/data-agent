package com.example.dataagent.web;

import com.example.dataagent.gate.GateIssue;
import com.example.dataagent.verify.Verdict;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.LongAdder;

/**
 * 进程内指标：计数器与固定桶直方图，输出 Prometheus 文本格式。
 *
 * <p>为什么不引 Micrometer：本项目只需要十来个计数器，
 * 多一个依赖就多一份版本与漏洞负担。
 *
 * <p>为什么标签值只能来自枚举与常量：一旦把租户名、SQL、请求 ID 当标签，
 * 指标就会随流量无限增长（基数爆炸），并且把业务数据泄露到不需要鉴权的指标端点。
 * 所以这里的标签参数类型是枚举或 {@link String} 常量，绝不来自请求内容。
 */
public class Metrics {

    /** 耗时直方图的桶上界（毫秒）。覆盖「快请求」到「模型复核」的量级。 */
    static final long[] DURATION_BUCKETS_MILLIS = {50, 100, 250, 500, 1_000, 2_500, 5_000, 10_000, 30_000};

    private final Map<String, LongAdder> counters = new ConcurrentHashMap<>();
    private final Map<String, LongAdder[]> durationBuckets = new ConcurrentHashMap<>();
    private final Map<String, LongAdder> durationSums = new ConcurrentHashMap<>();
    private final Map<String, LongAdder> durationCounts = new ConcurrentHashMap<>();

    /** 请求计数，按状态码。 */
    public void requestFinished(int statusCode, long elapsedMillis) {
        counter("dataagent_requests_total{status=\"" + statusClass(statusCode) + "\"}").increment();
        observeDuration("dataagent_request_duration_millis", elapsedMillis);
    }

    /** 门禁拦截，按原因类别。 */
    public void gateBlocked(GateIssue issue) {
        String reason = issue == null ? "UNKNOWN" : issue.name();
        counter("dataagent_gate_blocks_total{reason=\"" + reason + "\"}").increment();
    }

    /** 复核判定，按三级结论。 */
    public void reviewVerdict(Verdict verdict) {
        String label = verdict == null ? "UNKNOWN" : verdict.name();
        counter("dataagent_review_verdicts_total{verdict=\"" + label + "\"}").increment();
    }

    /** 限流拒绝。 */
    public void rateLimited() {
        counter("dataagent_ratelimit_rejected_total").increment();
    }

    /** 限流存储故障（此时请求被放行）。 */
    public void rateLimitStoreError() {
        counter("dataagent_ratelimit_store_errors_total").increment();
    }

    /**
     * 一个计数器的当前值，便于测试断言。
     *
     * @param name 指标名（含标签）
     * @return 当前值
     */
    public long counterValue(String name) {
        LongAdder adder = counters.get(name);
        return adder == null ? 0L : adder.sum();
    }

    /**
     * 渲染为 Prometheus 文本格式。
     *
     * @return 文本
     */
    public String render() {
        StringBuilder out = new StringBuilder();
        counters.entrySet().stream().sorted(Map.Entry.comparingByKey())
                .forEach(entry -> out.append(entry.getKey()).append(' ').append(entry.getValue().sum()).append('\n'));
        durationBuckets.entrySet().stream().sorted(Map.Entry.comparingByKey()).forEach(entry -> {
            String base = entry.getKey();
            LongAdder[] buckets = entry.getValue();
            long cumulative = 0;
            for (int i = 0; i < DURATION_BUCKETS_MILLIS.length; i++) {
                cumulative += buckets[i].sum();
                out.append(base).append("_bucket{le=\"").append(DURATION_BUCKETS_MILLIS[i]).append("\"} ")
                        .append(cumulative).append('\n');
            }
            long total = durationCounts.getOrDefault(base, new LongAdder()).sum();
            out.append(base).append("_bucket{le=\"+Inf\"} ").append(total).append('\n');
            out.append(base).append("_sum ").append(durationSums.getOrDefault(base, new LongAdder()).sum()).append('\n');
            out.append(base).append("_count ").append(total).append('\n');
        });
        return out.toString();
    }

    private LongAdder counter(String name) {
        return counters.computeIfAbsent(name, ignored -> new LongAdder());
    }

    private void observeDuration(String name, long millis) {
        LongAdder[] buckets = durationBuckets.computeIfAbsent(name, ignored -> newBuckets());
        for (int i = 0; i < DURATION_BUCKETS_MILLIS.length; i++) {
            if (millis <= DURATION_BUCKETS_MILLIS[i]) {
                buckets[i].increment();
                break;
            }
        }
        durationSums.computeIfAbsent(name, ignored -> new LongAdder()).add(millis);
        durationCounts.computeIfAbsent(name, ignored -> new LongAdder()).increment();
    }

    private static LongAdder[] newBuckets() {
        LongAdder[] buckets = new LongAdder[DURATION_BUCKETS_MILLIS.length];
        for (int i = 0; i < buckets.length; i++) {
            buckets[i] = new LongAdder();
        }
        return buckets;
    }

    private static String statusClass(int statusCode) {
        // 状态码本身是有界的（100..599），可以直接当标签：
        // 它既不会基数爆炸，也不携带任何业务数据。
        return statusCode < 100 || statusCode > 599 ? "unknown" : String.valueOf(statusCode);
    }
}
