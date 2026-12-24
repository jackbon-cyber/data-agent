package com.example.dataagent.web;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import org.junit.jupiter.api.Test;

/**
 * 审计轮转：过期文件必须被清理，且只清理自己的文件。
 *
 * <p>为什么必须测「不误删」：审计目录是可配置的，可能指向一个
 * 还放着别的文件的目录；按「最旧的文件」删除会毁掉别人的数据。
 */
class AuditLogRotationTest {

    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("yyyy-MM-dd");

    private Path tempDir() throws Exception {
        return Files.createTempDirectory("audit-rotation-");
    }

    @Test
    void expiredFilesAreRemovedAndRecentKept() throws Exception {
        Path dir = tempDir();
        Path old = dir.resolve(LocalDate.now().minusDays(40).format(DAY) + ".jsonl");
        Path recent = dir.resolve(LocalDate.now().minusDays(1).format(DAY) + ".jsonl");
        Files.writeString(old, "{}\n");
        Files.writeString(recent, "{}\n");

        AuditLog audit = new AuditLog(dir, 30);
        int removed = audit.prune();

        assertEquals(1, removed);
        assertFalse(Files.exists(old), "超过留存天数的文件必须被删除");
        assertTrue(Files.exists(recent), "未过期的文件必须保留");
    }

    @Test
    void otherFilesAreNeverDeleted() throws Exception {
        Path dir = tempDir();
        Path foreign = dir.resolve("important.txt");
        Path foreignJsonl = dir.resolve("backup.jsonl");
        Files.writeString(foreign, "别删我");
        Files.writeString(foreignJsonl, "别删我");

        new AuditLog(dir, 1).prune();

        assertTrue(Files.exists(foreign), "非审计命名的文件不能被删除");
        assertTrue(Files.exists(foreignJsonl), "命名模式不匹配的 jsonl 也不能被删除");
    }

    @Test
    void retentionMustBePositive() {
        org.junit.jupiter.api.Assertions.assertThrows(IllegalArgumentException.class,
                () -> new AuditLog(Path.of("target/audit"), 0));
    }

    @Test
    void recordWritesTraceAndSpans() throws Exception {
        Path dir = tempDir();
        AuditLog audit = new AuditLog(dir);
        TraceContext trace = TraceContext.newRoot(1.0);
        TraceContext.Span span = trace.startSpan("sql.execute");
        span.end();

        audit.record(new AuditLog.Entry("req-1", "acme", "有效点击率", "select 1", true,
                "PASSED", true, 5L, 200, null), trace);

        String line = Files.readString(audit.todayFile());
        assertTrue(line.contains(trace.traceId()), line);
        assertTrue(line.contains("sql.execute"), "span 名称必须落盘：" + line);
        assertTrue(line.contains("traceId"), line);
    }
}
