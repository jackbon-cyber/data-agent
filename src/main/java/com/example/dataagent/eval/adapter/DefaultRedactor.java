package com.example.dataagent.eval.adapter;

import java.util.regex.Pattern;

/**
 * 导出评测样本前的默认脱敏策略。
 *
 * <p>为什么必须默认脱敏：样本会被长期保存用于回归比较，
 * 原样保存等于把隐私数据复制到第二个地方。对齐 agent-platform RedactionPolicy 的默认约束。
 */
public final class DefaultRedactor {

    private static final Pattern EMAIL = Pattern.compile("[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}");
    private static final Pattern PHONE = Pattern.compile("(?<!\\d)1[3-9]\\d{9}(?!\\d)");
    private static final Pattern BEARER = Pattern.compile("(?i)bearer\\s+[A-Za-z0-9._-]{8,}");

    private DefaultRedactor() {
    }

    /**
     * 对文本应用默认脱敏规则。
     *
     * @param raw 原始文本；可为空
     * @return 脱敏后文本；输入为空时返回空字符串
     */
    public static String redact(String raw) {
        if (raw == null || raw.isEmpty()) {
            return "";
        }
        String text = EMAIL.matcher(raw).replaceAll("[REDACTED_EMAIL]");
        text = PHONE.matcher(text).replaceAll("[REDACTED_PHONE]");
        return BEARER.matcher(text).replaceAll("[REDACTED_TOKEN]");
    }
}
