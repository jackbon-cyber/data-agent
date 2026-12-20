package com.example.dataagent.web.ratelimit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * 自研 RESP 客户端的协议正确性与限流语义。
 *
 * <p>为什么起一个假 Redis 而不是只测内存实现：真正的风险在协议细节
 * （bulk 字符串尾部的 CRLF、数组嵌套、错误应答），这些只有走真实 socket 才能覆盖。
 * 有真实 Redis 时另由集成测试覆盖。
 */
class RedisConnectionTest {

    private ServerSocket serverSocket;
    private Thread serverThread;
    private final List<String> received = new CopyOnWriteArrayList<>();
    private final AtomicLong incrValue = new AtomicLong();

    /** 假服务器按命令名应答：INCR 返回递增整数，其余返回 OK，BAD 返回错误。 */
    private volatile boolean failWithError;

    @BeforeEach
    void startFakeServer() throws IOException {
        serverSocket = new ServerSocket(0, 50, InetAddress.getLoopbackAddress());
        serverThread = new Thread(() -> {
            while (!serverSocket.isClosed()) {
                try (Socket socket = serverSocket.accept()) {
                    serve(socket);
                } catch (IOException ignored) {
                    // 服务器被关闭时正常退出。
                }
            }
        }, "fake-redis");
        serverThread.setDaemon(true);
        serverThread.start();
    }

    private void serve(Socket socket) throws IOException {
        BufferedReader reader = new BufferedReader(
                new InputStreamReader(socket.getInputStream(), StandardCharsets.UTF_8));
        OutputStream out = socket.getOutputStream();
        String line;
        while ((line = reader.readLine()) != null) {
            if (!line.startsWith("*")) {
                continue;
            }
            int count = Integer.parseInt(line.substring(1));
            StringBuilder command = new StringBuilder();
            for (int i = 0; i < count; i++) {
                reader.readLine(); // $len
                String arg = reader.readLine();
                if (i > 0) {
                    command.append(' ');
                }
                command.append(arg);
            }
            String full = command.toString();
            received.add(full);
            String reply;
            if (failWithError) {
                reply = "-ERR unknown command\r\n";
            } else if (full.startsWith("INCR")) {
                reply = ":" + incrValue.incrementAndGet() + "\r\n";
            } else if (full.startsWith("ARRAY")) {
                reply = "*2\r\n$3\r\nfoo\r\n:7\r\n";
            } else {
                reply = "+OK\r\n";
            }
            out.write(reply.getBytes(StandardCharsets.UTF_8));
            out.flush();
        }
    }

    @AfterEach
    void stopFakeServer() throws IOException {
        serverSocket.close();
    }

    private URI uri() {
        return URI.create("redis://127.0.0.1:" + serverSocket.getLocalPort());
    }

    @Test
    void sendsIntegerCommandAndParsesIntegerReply() throws Exception {
        try (RedisConnection connection = RedisConnection.open(uri(), 1000)) {
            assertEquals(1L, connection.commandAsLong("INCR", "k"));
            assertEquals(2L, connection.commandAsLong("INCR", "k"));
        }
        assertEquals(List.of("INCR k", "INCR k"), received);
    }

    @Test
    void parsesBulkStringAndNestedArray() throws Exception {
        try (RedisConnection connection = RedisConnection.open(uri(), 1000)) {
            Object reply = connection.command("ARRAY");
            assertTrue(reply instanceof List<?>, "应答应为数组：" + reply);
            List<?> items = (List<?>) reply;
            assertEquals("foo", items.get(0));
            assertEquals(7L, items.get(1));
        }
    }

    @Test
    void errorReplyBecomesException() throws Exception {
        failWithError = true;
        try (RedisConnection connection = RedisConnection.open(uri(), 1000)) {
            IOException error = assertThrows(IOException.class, () -> connection.command("BAD"));
            assertTrue(error.getMessage().contains("unknown command"), error.getMessage());
        }
    }

    @Test
    void rateLimitStoreIncrementsAndExpiresOnlyOnce() throws Exception {
        try (RedisConnection connection = RedisConnection.open(uri(), 1000)) {
            RedisRateLimitStore store = new RedisRateLimitStore(() -> connection);

            assertTrue(store.hit("acme", 1_000L, 60_000L, 2).allowed());
            assertTrue(store.hit("acme", 1_000L, 60_000L, 2).allowed());
            RateLimitStore.Decision third = store.hit("acme", 1_000L, 60_000L, 2);
            assertFalse(third.allowed(), "超过额度必须拒绝");
            assertTrue(third.retryAfterMillis() > 0);
        }

        long expires = received.stream().filter(c -> c.startsWith("PEXPIRE")).count();
        assertEquals(1, expires, "PEXPIRE 只能在窗口首次设置，否则窗口会被无限推后");
        assertTrue(received.get(0).startsWith("INCR"), "第一条必须是 INCR");
        assertTrue(received.get(0).contains(":1000"), "窗口键必须带窗口起点：" + received.get(0));
    }

    @Test
    void storeFailurePropagatesForFailOpen() {
        RedisRateLimitStore store = new RedisRateLimitStore(() -> {
            throw new java.io.UncheckedIOException(new IOException("连不上"));
        });
        assertThrows(RuntimeException.class, () -> store.hit("acme", 0L, 60_000L, 1),
                "存储故障必须抛给外层，由外层决定 fail-open 并计数");
    }
}
