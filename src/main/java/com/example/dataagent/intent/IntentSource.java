package com.example.dataagent.intent;

/**
 * 意图来源。
 *
 * <p>为什么要在响应里可见：回退是正常的，静默回退会让人以为模型解析成功了。
 */
public enum IntentSource {
    /** 由模型从自然语言解析。 */
    LLM,
    /** 使用调用方显式给出的参数。 */
    EXPLICIT
}
