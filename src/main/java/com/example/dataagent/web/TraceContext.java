package com.example.dataagent.web;

import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.concurrent.ThreadLocalRandom;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * W3C 追踪上下文：解析、生成与子 span 记录。
 *
 * <p>为什么用标准格式而不是自定义请求 ID：请求 ID 是人读的短标识，
 * 但只有标准格式才能与网关、前端、其他服务串起来。
 *
 * <p>为什么非法请求头只是被忽略：请求头是不可信输入，
 * 因为一个格式错误的头就拒绝整个请求，等于把可用性交给调用方。
 */
public final class TraceContext {

    /** 请求/响应头名。 */
    public static final String HEADER = "traceparent";

    // 版本-32位trace-16位span-标志。版本只接受 00：其他版本语义未知，不能假装懂。
    private static final Pattern TRACEPARENT =
            Pattern.compile("^([0-9a-f]{2})-([0-9a-f]{32})-([0-9a-f]{16})-([0-9a-f]{2})$");
    private static final String VERSION = "00";
    private static final String ZERO_TRACE = "0".repeat(32);
    private static final String ZERO_SPAN = "0".repeat(16);
    private static final int FLAG_SAMPLED = 0x01;

    private final String traceId;
    private final String spanId;
    private final boolean sampled;
    private final List<Span> spans;

    private TraceContext(String traceId, String spanId, boolean sampled, List<Span> spans) {
        this.traceId = traceId;
        this.spanId = spanId;
        this.sampled = sampled;
        this.spans = spans;
    }

    /**
     * 从请求头解析；缺失或非法时按采样率新建一个根上下文。
     *
     * @param header 请求头值，可空
     * @param sampleRate 采样率 0..1
     * @return 追踪上下文
     */
    public static TraceContext fromHeaderOrNew(String header, double sampleRate) {
        TraceContext parsed = parse(header);
        return parsed != null ? parsed : newRoot(sampleRate);
    }

    /**
     * 解析 traceparent。
     *
     * @param header 请求头值
     * @return 上下文；缺失、格式错误或全零 ID 时为 null
     */
    public static TraceContext parse(String header) {
        if (header == null || header.isBlank()) {
            return null;
        }
        Matcher matcher = TRACEPARENT.matcher(header.trim().toLowerCase(java.util.Locale.ROOT));
        if (!matcher.matches() || !VERSION.equals(matcher.group(1))) {
            return null;
        }
        String traceId = matcher.group(2);
        String spanId = matcher.group(3);
        // 全零 ID 在规范里是非法的：它常表示「这个头不存在」，不能被当成真实 ID。
        if (ZERO_TRACE.equals(traceId) || ZERO_SPAN.equals(spanId)) {
            return null;
        }
        boolean sampled = (Integer.parseInt(matcher.group(4), 16) & FLAG_SAMPLED) != 0;
        return new TraceContext(traceId, spanId, sampled, new ArrayList<>());
    }

    /**
     * 新建根上下文。
     *
     * @param sampleRate 采样率 0..1
     * @return 上下文
     */
    public static TraceContext newRoot(double sampleRate) {
        boolean sampled = ThreadLocalRandom.current().nextDouble() < sampleRate;
        return new TraceContext(randomHex(16), randomHex(8), sampled, new ArrayList<>());
    }

    /**
     * 生成一个子 span 的上下文（同一 trace，新 span，父 span 是当前 span）。
     *
     * @param name span 名称
     * @return 子 span
     */
    public Span startSpan(String name) {
        Span span = new Span(name, randomHex(8), spanId, sampled);
        if (sampled) {
            spans.add(span);
        }
        return span;
    }

    /** 当前 trace ID。 */
    public String traceId() {
        return traceId;
    }

    /** 当前 span ID。 */
    public String spanId() {
        return spanId;
    }

    /** 是否采样。 */
    public boolean sampled() {
        return sampled;
    }

    /**
     * 记录下来的 span（未采样时为空）。
     *
     * @return span 列表
     */
    public List<Span> spans() {
        return List.copyOf(spans);
    }

    /**
     * 回写给调用方的 traceparent。
     *
     * @return 头值
     */
    public String header() {
        return VERSION + "-" + traceId + "-" + spanId + "-" + (sampled ? "01" : "00");
    }

    private static String randomHex(int bytes) {
        byte[] buffer = new byte[bytes];
        ThreadLocalRandom.current().nextBytes(buffer);
        return HexFormat.of().formatHex(buffer);
    }

    /**
     * 一段有名字、有耗时的工作。
     *
     * @param name 名称
     * @param spanId 自己的 ID
     * @param parentSpanId 父 span ID
     * @param sampled 是否记录
     */
    public static final class Span {
        private final String name;
        private final String spanId;
        private final String parentSpanId;
        private final boolean sampled;
        private final long startedAtMillis = System.currentTimeMillis();
        private long endedAtMillis;

        private Span(String name, String spanId, String parentSpanId, boolean sampled) {
            this.name = name;
            this.spanId = spanId;
            this.parentSpanId = parentSpanId;
            this.sampled = sampled;
        }

        /** 结束这个 span。 */
        public void end() {
            if (endedAtMillis == 0L) {
                endedAtMillis = System.currentTimeMillis();
            }
        }

        /** 名称。 */
        public String name() {
            return name;
        }

        /** 自己的 ID。 */
        public String spanId() {
            return spanId;
        }

        /** 父 span ID。 */
        public String parentSpanId() {
            return parentSpanId;
        }

        /** 耗时毫秒；未结束时按当前时间算。 */
        public long elapsedMillis() {
            long end = endedAtMillis == 0L ? System.currentTimeMillis() : endedAtMillis;
            return end - startedAtMillis;
        }

        /** 是否被记录。 */
        public boolean sampled() {
            return sampled;
        }
    }
}
