package com.example.dataagent.web;

import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.security.KeyStore;
import javax.net.ssl.KeyManagerFactory;
import javax.net.ssl.SSLContext;

/**
 * TLS 配置。
 *
 * <p>为什么必须支持 HTTPS：Bearer 令牌与查询结果都是明文，
 * 在不可信网络上以 HTTP 传输等同于公开。
 *
 * <p>证书来自环境变量指定的 PKCS12 文件，而不是硬编码或自签的默认值。
 *
 * @param sslContext 已初始化的上下文
 */
public record HttpsConfig(SSLContext sslContext) {

    /**
     * 从环境变量读取。
     *
     * <p>{@code TLS_KEYSTORE}、{@code TLS_KEYSTORE_PASSWORD}。
     * 未配置时返回 null，表示不启用 TLS（仅限本地）。
     *
     * @return 配置或 null
     */
    public static HttpsConfig fromEnvironment() {
        String keystore = System.getenv("TLS_KEYSTORE");
        String password = System.getenv("TLS_KEYSTORE_PASSWORD");
        if (keystore == null || keystore.isBlank()) {
            return null;
        }
        if (password == null) {
            throw new IllegalStateException("设置了 TLS_KEYSTORE 但没有 TLS_KEYSTORE_PASSWORD");
        }
        return new HttpsConfig(load(keystore, password));
    }

    /**
     * 装载密钥库。
     *
     * @param path PKCS12 路径
     * @param password 密码
     * @return SSL 上下文
     */
    public static SSLContext load(String path, String password) {
        try (InputStream in = new FileInputStream(path)) {
            KeyStore keyStore = KeyStore.getInstance("PKCS12");
            keyStore.load(in, password.toCharArray());
            KeyManagerFactory factory =
                    KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm());
            factory.init(keyStore, password.toCharArray());
            SSLContext context = SSLContext.getInstance("TLS");
            context.init(factory.getKeyManagers(), null, null);
            return context;
        } catch (IOException | java.security.GeneralSecurityException e) {
            throw new IllegalStateException("装载 TLS 证书失败：" + path, e);
        }
    }
}
