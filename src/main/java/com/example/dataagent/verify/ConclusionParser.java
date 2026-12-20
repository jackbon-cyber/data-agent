package com.example.dataagent.verify;

import com.example.dataagent.semantic.MetricDefinition;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.math.BigDecimal;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 把复核模型的原文解析成结构化结论。
 *
 * <p>为什么要容错外层格式：模型经常把 JSON 包在 ```json 代码块里，
 * 或者前后多写一句解释；因为这判复核失败，等于让格式噪声冒充结论分歧。
 *
 * <p>为什么内容不容错：数值必须是真正的数字，缺字段就是缺字段。
 * 把 "约 12%" 猜成 12，正是「看起来对」的失败模式。
 */
public final class ConclusionParser {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    private ConclusionParser() {
    }

    /**
     * 解析。
     *
     * @param answer 模型原文
     * @param metric 本次复核的口径；可空
     * @return 结构化结论；无法解析时为 null
     */
    public static StructuredConclusion parse(String answer, MetricDefinition metric) {
        JsonNode root = extractJson(answer);
        if (root == null || !root.isObject()) {
            return null;
        }

        Map<String, BigDecimal> values = numbers(root.path("values"));
        Map<String, String> dimensions = texts(root.path("dimensions"));
        if (values.isEmpty()) {
            // 没有数值的结论无法核对，也不应被当作独立结论使用。
            return null;
        }

        String metricName = root.path("metricName").asText("");
        if (metricName.isBlank()) {
            metricName = metric == null ? null : metric.name();
        }
        AssertionType assertion = assertion(root.path("assertion").asText(""));
        String conclusion = root.path("conclusion").asText("");
        String display = conclusion.isBlank() ? "复核给出 " + values : conclusion;

        return new StructuredConclusion(metricName, values, dimensions, assertion, display);
    }

    /**
     * 从任意文本中取出第一个完整的 JSON 对象。
     *
     * <p>按括号配对截取，而不是正则：正则遇到嵌套对象会截断。
     *
     * @param answer 原文
     * @return JSON 对象节点；找不到时为 null
     */
    private static JsonNode extractJson(String answer) {
        if (answer == null) {
            return null;
        }
        int start = answer.indexOf('{');
        while (start >= 0) {
            int end = matchingBrace(answer, start);
            if (end > start) {
                String candidate = answer.substring(start, end + 1);
                try {
                    JsonNode node = MAPPER.readTree(candidate);
                    if (node != null && node.isObject()) {
                        return node;
                    }
                } catch (Exception notJson) {
                    // 这段不是合法 JSON，继续找下一个 '{'。
                }
            }
            start = answer.indexOf('{', start + 1);
        }
        return null;
    }

    /** 找到与 start 处左括号配对的右括号；跳过字符串字面量里的括号。 */
    private static int matchingBrace(String text, int start) {
        int depth = 0;
        boolean inString = false;
        boolean escaped = false;
        for (int i = start; i < text.length(); i++) {
            char c = text.charAt(i);
            if (inString) {
                if (escaped) {
                    escaped = false;
                } else if (c == '\\') {
                    escaped = true;
                } else if (c == '"') {
                    inString = false;
                }
                continue;
            }
            if (c == '"') {
                inString = true;
            } else if (c == '{') {
                depth++;
            } else if (c == '}') {
                depth--;
                if (depth == 0) {
                    return i;
                }
            }
        }
        return -1;
    }

    private static Map<String, BigDecimal> numbers(JsonNode node) {
        Map<String, BigDecimal> values = new LinkedHashMap<>();
        if (!node.isObject()) {
            return values;
        }
        Iterator<Map.Entry<String, JsonNode>> fields = node.fields();
        while (fields.hasNext()) {
            Map.Entry<String, JsonNode> field = fields.next();
            JsonNode value = field.getValue();
            if (value.isNumber()) {
                values.put(field.getKey(), value.decimalValue());
            } else if (value.isTextual()) {
                try {
                    values.put(field.getKey(), new BigDecimal(value.asText().trim()));
                } catch (NumberFormatException notNumeric) {
                    // 文本不是数字：宁可不收录，也不猜。
                }
            }
        }
        return values;
    }

    private static Map<String, String> texts(JsonNode node) {
        Map<String, String> dimensions = new LinkedHashMap<>();
        if (!node.isObject()) {
            return dimensions;
        }
        Iterator<Map.Entry<String, JsonNode>> fields = node.fields();
        while (fields.hasNext()) {
            Map.Entry<String, JsonNode> field = fields.next();
            if (field.getValue().isTextual()) {
                dimensions.put(field.getKey(), field.getValue().asText());
            }
        }
        return dimensions;
    }

    private static AssertionType assertion(String raw) {
        if (raw == null || raw.isBlank()) {
            return AssertionType.UNKNOWN;
        }
        try {
            return AssertionType.valueOf(raw.trim().toUpperCase(java.util.Locale.ROOT));
        } catch (IllegalArgumentException unknown) {
            return AssertionType.UNKNOWN;
        }
    }
}
