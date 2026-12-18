package com.example.dataagent.llm;

/**
 * 模型配置。
 *
 * <p>为什么从环境变量读取：API Key 写进源码或配置文件的后果是
 * 一次提交就永久泄露。这里只接受环境变量，缺省直接报错而不是静默降级。
 *
 * @param baseUrl OpenAI 兼容端点
 * @param apiKey 密钥
 * @param model 模型名
 */
public record LlmConfig(String baseUrl, String apiKey, String model) {

    /** 默认模型：SQL 表达完整且延迟可接受。 */
    public static final String DEFAULT_MODEL = "qwen3.6-plus";

    /**
     * 从环境变量构造。
     *
     * @return 配置
     * @throws IllegalStateException 缺少必需变量时
     */
    public static LlmConfig fromEnvironment() {
        String baseUrl = System.getenv("LLM_BASE_URL");
        String apiKey = System.getenv("LLM_API_KEY");
        String model = System.getenv().getOrDefault("LLM_MODEL", DEFAULT_MODEL);
        if (baseUrl == null || baseUrl.isBlank()) {
            throw new IllegalStateException("缺少环境变量 LLM_BASE_URL");
        }
        if (apiKey == null || apiKey.isBlank()) {
            throw new IllegalStateException("缺少环境变量 LLM_API_KEY");
        }
        return new LlmConfig(baseUrl.replaceAll("/$", ""), apiKey, model);
    }

    /** 密钥脱敏，用于日志。 */
    public String maskedApiKey() {
        if (apiKey == null || apiKey.length() < 8) {
            return "***";
        }
        return apiKey.substring(0, 4) + "***" + apiKey.substring(apiKey.length() - 4);
    }
}
