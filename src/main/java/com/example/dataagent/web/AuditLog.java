package com.example.dataagent.web;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.Instant;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * 审计日志：每次分析请求一行 JSON，按天分文件，并按留存天数清理。
 *
 * <p>为什么落盘而不是只打控制台：审计必须能被外部读取与长期保存，
 * 只存在内存或滚动终端里的记录等于没有。
 *
 * <p>为什么在写入前脱敏：日志是最容易被复制转发的东西，
 * 令牌一旦进去就很难收回。
 *
 * <p>为什么必须清理：每天一个文件、每请求一行，长期运行必然会写满磁盘；
 * 「磁盘写满是必然事件，只是时间问题」，所以清理是功能而不是运维选项。
 */
public class AuditLog {

    // 日期格式必须是小写 yyyy：大写 YYYY 是「周所在的年」，跨年会写错年份。
    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("yyyy-MM-dd");
    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final Pattern BEARER = Pattern.compile("Bearer\\s+[^\\s\"]+", Pattern.CASE_INSENSITIVE);

    /** 审计文件命名：只认自己的格式，清理时绝不误删别的文件。 */
    private static final Pattern OWN_FILE = Pattern.compile("\\d{4}-\\d{2}-\\d{2}\\.jsonl");

    /** 默认留存天数。 */
    public static final int DEFAULT_RETENTION_DAYS = 30;

    private final Path directory;
    private final int retentionDays;
    private volatile LocalDate lastWrittenDay;

    public AuditLog(Path directory) {
        this(directory, DEFAULT_RETENTION_DAYS);
    }

    public AuditLog(Path directory, int retentionDays) {
        if (retentionDays <= 0) {
            throw new IllegalArgumentException("审计留存天数必须为正数，实际：" + retentionDays);
        }
        this.directory = directory;
        this.retentionDays = retentionDays;
    }

    /**
     * 一条审计记录。
     *
     * @param requestId 请求 ID
     * @param tenant 租户
     * @param metric 指标
     * @param sql 执行的 SQL
     * @param gatePassed 门禁是否通过
     * @param verdict 复核判定
     * @param trusted 是否可信
     * @param elapsedMillis 耗时
     * @param statusCode HTTP 结果码
     * @param reason 失败原因
     */
    public record Entry(String requestId, String tenant, String metric, String sql,
                        boolean gatePassed, String verdict, boolean trusted,
                        long elapsedMillis, int statusCode, String reason) {
    }

    /** 今天的审计文件。 */
    public Path todayFile() {
        return directory.resolve(LocalDate.now().format(DAY) + ".jsonl");
    }

    /**
     * 追加一条记录。
     *
     * @param entry 记录
     */
    public synchronized void record(Entry entry) {
        record(entry, null);
    }

    /**
     * 追加一条记录，并带上追踪信息。
     *
     * @param entry 记录
     * @param trace 追踪上下文；可空
     */
    public synchronized void record(Entry entry, TraceContext trace) {
        ObjectNode node = MAPPER.createObjectNode();
        node.put("time", Instant.now().toString());
        node.put("requestId", entry.requestId());
        node.put("tenant", redact(entry.tenant()));
        node.put("metric", redact(entry.metric()));
        node.put("sql", redact(entry.sql()));
        node.put("gatePassed", entry.gatePassed());
        node.put("verdict", entry.verdict());
        node.put("trusted", entry.trusted());
        node.put("elapsedMillis", entry.elapsedMillis());
        node.put("statusCode", entry.statusCode());
        node.put("reason", redact(entry.reason()));
        if (trace != null) {
            node.put("traceId", trace.traceId());
            node.put("spanId", trace.spanId());
            node.put("sampled", trace.sampled());
            appendSpans(node, trace.spans());
        }
        write(node);
    }

    private void appendSpans(ObjectNode node, List<TraceContext.Span> spans) {
        if (spans.isEmpty()) {
            return;
        }
        ArrayNode array = node.putArray("spans");
        for (TraceContext.Span span : spans) {
            ObjectNode item = array.addObject();
            item.put("name", span.name());
            item.put("spanId", span.spanId());
            item.put("parentSpanId", span.parentSpanId());
            item.put("elapsedMillis", span.elapsedMillis());
        }
    }

    private void write(ObjectNode node) {
        LocalDate today = LocalDate.now();
        try {
            Files.createDirectories(directory);
            // 跨天时先清理：只在启动时清理的话，常驻实例永远不会清理。
            if (lastWrittenDay != null && !lastWrittenDay.equals(today)) {
                prune();
            }
            lastWrittenDay = today;
            Files.writeString(todayFile(), node + System.lineSeparator(),
                    StandardOpenOption.CREATE, StandardOpenOption.APPEND);
        } catch (IOException e) {
            throw new UncheckedIOException("写审计日志失败", e);
        }
    }

    /**
     * 删除超过留存天数的审计文件。
     *
     * <p>只匹配自身命名模式：审计目录可能被指向一个还放着别的文件的目录，
     * 按「目录里最旧的文件」删除会误删别人的数据。
     *
     * @return 删除的文件数
     */
    public synchronized int prune() {
        if (!Files.isDirectory(directory)) {
            return 0;
        }
        LocalDate cutoff = LocalDate.now().minusDays(retentionDays);
        int removed = 0;
        try (Stream<Path> files = Files.list(directory)) {
            for (Path file : files.toList()) {
                String name = file.getFileName().toString();
                if (!OWN_FILE.matcher(name).matches()) {
                    continue;
                }
                LocalDate day = LocalDate.parse(name.substring(0, name.length() - ".jsonl".length()), DAY);
                if (day.isBefore(cutoff)) {
                    try {
                        Files.deleteIfExists(file);
                        removed++;
                    } catch (IOException e) {
                        // 清理失败不能拖垮请求：审计写入比清理重要。
                        System.err.println("清理审计文件失败 " + file + "：" + e.getMessage());
                    }
                }
            }
        } catch (IOException e) {
            System.err.println("列出审计目录失败 " + directory + "：" + e.getMessage());
        }
        return removed;
    }

    /** 留存天数。 */
    public int retentionDays() {
        return retentionDays;
    }

    /** 去掉授权头原文与可能的密钥片段。 */
    private String redact(String value) {
        if (value == null) {
            return null;
        }
        return BEARER.matcher(value).replaceAll("Bearer ***");
    }
}
