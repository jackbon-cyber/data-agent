package com.example.dataagent.web.ratelimit;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.Closeable;
import java.io.EOFException;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/**
 * 极小的 Redis 客户端：只实现 RESP2 的请求编码与应答解析。
 *
 * <p>为什么不引 SDK：本项目只需要几条命令，多一个依赖就多一份版本与漏洞负担。
 * 真正难的部分（集群、连接池、重订阅）这里一概不需要，因为限流只做同步短命令。
 *
 * <p>为什么不是线程安全：每个使用者各自持有连接并由外层串行化，
 * 共享一个连接会让并发请求的应答互相错位，那比慢一点严重得多。
 */
public class RedisConnection implements Closeable {

    private static final String CRLF = "\r\n";

    private final Socket socket;
    private final InputStream in;
    private final OutputStream out;

    private RedisConnection(Socket socket) throws IOException {
        this.socket = socket;
        this.in = new BufferedInputStream(socket.getInputStream());
        this.out = new BufferedOutputStream(socket.getOutputStream());
    }

    /**
     * 连接。
     *
     * @param uri 形如 {@code redis://host:6379}，可带密码 {@code redis://:password@host:6379}
     * @param timeoutMillis 连接与读写的超时
     * @return 连接
     * @throws IOException 连不上
     */
    public static RedisConnection open(URI uri, int timeoutMillis) throws IOException {
        String host = uri.getHost() == null ? "localhost" : uri.getHost();
        int port = uri.getPort() <= 0 ? 6379 : uri.getPort();
        Socket socket = new Socket();
        socket.connect(new InetSocketAddress(host, port), timeoutMillis);
        // 读超时必须设：Redis 无响应时不能把请求线程永远挂住。
        socket.setSoTimeout(timeoutMillis);
        RedisConnection connection = new RedisConnection(socket);
        if (uri.getUserInfo() != null && !uri.getUserInfo().isBlank()) {
            String password = uri.getUserInfo().contains(":")
                    ? uri.getUserInfo().substring(uri.getUserInfo().indexOf(':') + 1)
                    : uri.getUserInfo();
            if (!password.isBlank()) {
                connection.command("AUTH", password);
            }
        }
        return connection;
    }

    /**
     * 发一条命令并读取应答。
     *
     * @param args 命令与参数，第一个是命令名
     * @return 应答：字符串、整数或列表；nil 返回 null
     * @throws IOException 网络失败
     */
    public Object command(String... args) throws IOException {
        writeCommand(args);
        return readReply();
    }

    /** 发一条命令并期望整数应答。 */
    public long commandAsLong(String... args) throws IOException {
        Object reply = command(args);
        if (reply instanceof Long value) {
            return value;
        }
        throw new IOException("期望整数应答，实际：" + reply);
    }

    private void writeCommand(String[] args) throws IOException {
        StringBuilder builder = new StringBuilder();
        builder.append('*').append(args.length).append(CRLF);
        for (String arg : args) {
            byte[] bytes = arg.getBytes(StandardCharsets.UTF_8);
            builder.append('$').append(bytes.length).append(CRLF).append(arg).append(CRLF);
        }
        out.write(builder.toString().getBytes(StandardCharsets.UTF_8));
        out.flush();
    }

    private Object readReply() throws IOException {
        int type = in.read();
        if (type == -1) {
            throw new EOFException("Redis 连接已关闭");
        }
        String line = readLine();
        return switch (type) {
            case '+' -> line;
            case '-' -> throw new IOException("Redis 错误：" + line);
            case ':' -> Long.parseLong(line);
            case '$' -> readBulk(Integer.parseInt(line));
            case '*' -> readArray(Integer.parseInt(line));
            default -> throw new IOException("无法识别的 RESP 应答类型：" + (char) type);
        };
    }

    private String readBulk(int length) throws IOException {
        if (length < 0) {
            return null;
        }
        byte[] body = in.readNBytes(length);
        if (body.length != length) {
            throw new EOFException("Redis 应答被截断");
        }
        // 尾部 CRLF 必须读掉，否则下一条应答会错位。
        readLine();
        return new String(body, StandardCharsets.UTF_8);
    }

    private List<Object> readArray(int length) throws IOException {
        List<Object> items = new ArrayList<>();
        if (length < 0) {
            return items;
        }
        for (int i = 0; i < length; i++) {
            items.add(readReply());
        }
        return items;
    }

    private String readLine() throws IOException {
        StringBuilder builder = new StringBuilder();
        int previous = -1;
        int current;
        while ((current = in.read()) != -1) {
            if (previous == '\r' && current == '\n') {
                builder.setLength(builder.length() - 1);
                return builder.toString();
            }
            builder.append((char) current);
            previous = current;
        }
        throw new EOFException("Redis 应答在换行前结束");
    }

    @Override
    public void close() throws IOException {
        socket.close();
    }
}
