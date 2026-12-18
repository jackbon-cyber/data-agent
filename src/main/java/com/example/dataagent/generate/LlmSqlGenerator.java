package com.example.dataagent.generate;

import com.example.dataagent.llm.ChatClient;
import com.example.dataagent.semantic.MetricDefinition;
import java.util.List;

/**
 * 由大模型生成 SQL。
 *
 * <p>为什么提示里给出精确的表结构：模型最容易犯的错不是语法，而是
 * 编造列名。给全字段比让它猜便宜得多。
 *
 * <p>注意：强制过滤不依赖模型是否记得。门禁会独立检查，
 * 因为「让模型自己保证口径」正是要避免的。
 */
public class LlmSqlGenerator implements SqlGenerator {

    private static final String SYSTEM_PROMPT = """
            你是数据分析 SQL 生成器。只输出一条可在 H2 上执行的 SELECT 语句。
            规则：
            - 只能使用给定的表与列，不得编造。
            - 指标表达式必须原样使用给定的口径表达式。
            - 必须包含口径要求的全部强制过滤条件。
            - 不要输出解释、注释或 markdown 代码块，只输出 SQL 本身。
            """;

    private final ChatClient client;

    public LlmSqlGenerator(ChatClient client) {
        this.client = client;
    }

    @Override
    public String generate(QueryIntent intent, MetricDefinition metric) {
        StringBuilder prompt = new StringBuilder();
        prompt.append("表：").append(intent.table()).append('\n');
        prompt.append("可用列：").append(intent.availableColumns()).append('\n');
        if (metric != null) {
            prompt.append("指标名：").append(metric.name()).append('\n');
            prompt.append("指标表达式：").append(metric.expression()).append('\n');
            prompt.append("强制过滤：").append(metric.requiredFilters()).append('\n');
        }
        if (intent.dimension() != null && !intent.dimension().isBlank()) {
            prompt.append("分组维度：").append(intent.dimension()).append('\n');
        }
        if (!intent.filters().isEmpty()) {
            prompt.append("额外过滤：").append(intent.filters()).append('\n');
        }
        prompt.append("请输出 SQL。");

        String raw = client.complete(SYSTEM_PROMPT, prompt.toString());
        return stripCodeFence(raw);
    }

    /**
     * 去掉模型常见的 markdown 代码块包裹，并把多行压成一行。
     *
     * @param raw 原始返回
     * @return 纯 SQL
     */
    public static String stripCodeFence(String raw) {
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
        List<String> lines = text.lines().filter(line -> !line.isBlank()).toList();
        return String.join(" ", lines).trim();
    }
}
