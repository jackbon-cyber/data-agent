package com.example.dataagent.web;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.regex.Pattern;

/**
 * 审计日志：每次分析请求一行 JSON，按天分文件。
 *
 * <p>为什么落盘而不是只打控制台：审计必须能被外部读取与长期保存，
 * 只存在内存或滚动终端里的记录等于没有。
 *
 * <p>为什么在写入前脱敏：日志是最容易被复制转发的东西，
 * 令牌一旦进去就很难收回。
 */
public class AuditLog {

    // 日期格式必须是小写 yyyy：大写 YYYY 是「周所在的年」，跨年会写错年份。
    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("yyyy-MM-dd");
    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final Pattern BEARER = Pattern.compile("Bearer\\s+[^\\s\"]+", Pattern.CASE_INSENSITIVE);

    private final Path directory;

    public AuditLog(Path directory) {
        this.directory = directory;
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
        ObjectNode node = MAPPER.createObjectNode();
        node.put("time", java.time.Instant.now().toString());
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
        try {
            Files.createDirectories(directory);
            Files.writeString(todayFile(), node + System.lineSeparator(),
                    StandardOpenOption.CREATE, StandardOpenOption.APPEND);
        } catch (IOException e) {
            throw new UncheckedIOException("写审计日志失败", e);
        }
    }

    /** 去掉授权头原文与可能的密钥片段。 */
    private String redact(String value) {
        if (value == null) {
            return null;
        }
        return BEARER.matcher(value).replaceAll("Bearer ***");
    }
}
