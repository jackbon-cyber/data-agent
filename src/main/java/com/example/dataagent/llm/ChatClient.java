package com.example.dataagent.llm;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;

/**
 * OpenAI 兼容的对话补全客户端（JDK HttpClient，不引入 SDK）。
 *
 * <p>为什么手写而不引 SDK：只需要一个 POST，多一个依赖就多一份版本与漏洞负担。
 */
public class ChatClient {

    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final Duration TIMEOUT = Duration.ofSeconds(120);

    private final LlmConfig config;
    private final HttpClient http;

    public ChatClient(LlmConfig config) {
        this.config = config;
        this.http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(20)).build();
    }

    /**
     * 发起一次对话补全。
     *
     * @param systemPrompt 系统提示
     * @param userPrompt 用户提示
     * @return 模型返回的文本
     * @throws LlmException 调用失败时
     */
    public String complete(String systemPrompt, String userPrompt) {
        ObjectNode body = MAPPER.createObjectNode();
        body.put("model", config.model());
        ArrayNode messages = body.putArray("messages");
        messages.addObject().put("role", "system").put("content", systemPrompt);
        messages.addObject().put("role", "user").put("content", userPrompt);
        body.put("temperature", 0);

        HttpRequest request = HttpRequest.newBuilder()
                .uri(URI.create(config.baseUrl() + "/chat/completions"))
                .timeout(TIMEOUT)
                .header("Authorization", "Bearer " + config.apiKey())
                .header("Content-Type", "application/json; charset=utf-8")
                .POST(HttpRequest.BodyPublishers.ofString(body.toString(), StandardCharsets.UTF_8))
                .build();
        try {
            HttpResponse<String> response = http.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            if (response.statusCode() >= 300) {
                throw new LlmException("模型调用失败，HTTP " + response.statusCode() + "：" + response.body());
            }
            JsonNode json = MAPPER.readTree(response.body());
            JsonNode content = json.path("choices").path(0).path("message").path("content");
            if (content.isMissingNode()) {
                throw new LlmException("模型返回中没有 content：" + response.body());
            }
            return content.asText();
        } catch (IOException e) {
            throw new LlmException("模型调用失败：" + e.getMessage(), e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new LlmException("模型调用被中断", e);
        }
    }
}
