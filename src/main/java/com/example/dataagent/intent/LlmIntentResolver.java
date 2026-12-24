package com.example.dataagent.intent;

import com.example.dataagent.generate.QueryIntent;
import com.example.dataagent.llm.ChatClient;
import com.example.dataagent.semantic.SemanticRegistry;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.ArrayList;
import java.util.List;

/**
 * 由模型从自然语言解析意图。
 *
 * <p>为什么提示里只给元数据摘要、不给任何 SQL：解析步骤不该拥有执行能力，
 * 它只决定「查什么」，不决定「怎么查」。
 *
 * <p>为什么要求 JSON：自由文本还得再解析一次，格式错误就变成了另一类失败。
 */
public class LlmIntentResolver implements IntentResolver {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    private static final String SYSTEM_PROMPT = """
            你是查询意图解析器。把用户的提问解析成 JSON，不要输出任何 SQL。
            输出格式：{"metric": "...", "table": "...", "dimension": "...", "filters": ["列 = 值"]}
            规则：
            - metric 必须是给定的指标之一，否则为 null。
            - table 必须是给定的表之一。
            - dimension 必须是该表的列之一，否则为 null。
            - 不要编造列名。只输出 JSON 本身。
            """;

    private final SemanticRegistry registry;
    private final ChatClient client;

    public LlmIntentResolver(SemanticRegistry registry, ChatClient client) {
        this.registry = registry;
        this.client = client;
    }

    @Override
    public ResolvedIntent resolve(String tenant, String question, QueryIntent explicit) {
        StringBuilder prompt = new StringBuilder();
        prompt.append("提问：").append(question).append('\n');
        prompt.append("可用指标：").append(registry.metricNames(tenant)).append('\n');
        for (String object : registry.objectNames(tenant)) {
            prompt.append("表 ").append(object).append(" 的列：").append(registry.columns(tenant, object))
                    .append('\n');
        }
        if (explicit != null) {
            prompt.append("调用方已给参数（可作为参考）：").append(explicit).append('\n');
        }

        String raw = client.complete(SYSTEM_PROMPT, prompt.toString());
        JsonNode json;
        try {
            json = MAPPER.readTree(stripFence(raw));
        } catch (Exception e) {
            throw new IllegalArgumentException("意图格式不正确：" + raw);
        }

        String metric = textOrNull(json, "metric");
        String table = textOrNull(json, "table");
        String dimension = textOrNull(json, "dimension");
        List<String> filters = new ArrayList<>();
        json.path("filters").forEach(node -> filters.add(node.asText()));

        if (table == null && explicit != null) {
            table = explicit.table();
        }
        List<String> columns = table == null ? List.of() : registry.columns(tenant, table);
        return new ResolvedIntent(new QueryIntent(metric, table, dimension, filters, columns), IntentSource.LLM);
    }

    private String textOrNull(JsonNode json, String field) {
        JsonNode node = json.path(field);
        return node.isMissingNode() || node.isNull() || node.asText().isBlank() ? null : node.asText();
    }

    private String stripFence(String raw) {
        String text = raw == null ? "" : raw.trim();
        if (text.startsWith("```")) {
            int firstLineEnd = text.indexOf('\n');
            if (firstLineEnd > 0) {
                text = text.substring(firstLineEnd + 1);
            }
            int fence = text.lastIndexOf("```");
            if (fence >= 0) {
                text = text.substring(0, fence);
            }
        }
        return text.trim();
    }
}
