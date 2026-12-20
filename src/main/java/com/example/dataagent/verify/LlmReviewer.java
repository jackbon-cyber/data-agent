package com.example.dataagent.verify;

import com.example.dataagent.generate.QueryExecutor;
import com.example.dataagent.generate.QueryResult;
import com.example.dataagent.llm.ChatClient;
import java.util.ArrayList;
import java.util.List;

/**
 * 由大模型做盲审：先独立重跑 SQL，再把四样材料交给模型独立成文。
 *
 * <p>为什么重跑在模型之前：模型可以对着任何数字写出合理的话，
 * 只有真实执行才能证明这组数字确实来自这条 SQL。
 *
 * <p>为什么提示里没有草稿：隔离靠输入，不靠叮嘱。
 */
public class LlmReviewer implements BlindReviewer {

    /**
     * 格式失败后的最大重试次数。
     *
     * <p>为什么是常量而不是配置：模型陷入同样的错误时再多重试只是烧钱，
     * 一次足以覆盖格式抖动。
     */
    static final int MAX_FORMAT_RETRIES = 1;

    private static final String SYSTEM_PROMPT = """
            你是独立的复核者。你会收到：原始问题、指标口径、SQL、查询结果。
            你的职责：
            1. 判断这组数据能否回答该问题。
            2. 只依据给你的四样材料，独立给出结论，不得臆测原因，不得夸大。
            3. 必须输出一个 JSON 对象，不要输出其他文字，不要用代码块包裹。

            JSON 字段：
            - "metricName"：指标口径名，必须与给你的口径名完全一致。
            - "values"：对象，键是结果里的列名，值是你在结果中核对到的数值。
            - "dimensions"：对象，键是结果里的列名，值是维度取值（文本）。
            - "assertion"：枚举，取 DECREASE / INCREASE / TOP_SHARE / EQUALS / UNKNOWN。
              仅当数据本身支持趋势或占比时才用前三种；只是陈述数值时用 EQUALS。
            - "conclusion"：一句话结论，必须包含具体数字。
            """;

    private final ChatClient client;
    private final QueryExecutor executor;

    public LlmReviewer(ChatClient client, QueryExecutor executor) {
        this.client = client;
        this.executor = executor;
    }

    @Override
    public ReviewOpinion review(BlindReviewInput input) {
        if (input.sql() == null || input.sql().isBlank()) {
            return new ReviewOpinion(Verdict.FAILED, null, List.of("没有可审的 SQL"), "重新生成");
        }
        QueryResult rerun = executor.execute(input.sql());
        if (rerun.failed()) {
            return new ReviewOpinion(Verdict.FAILED, null,
                    List.of("复核执行失败：" + rerun.error()), "修正 SQL 后重试");
        }
        if (!sameData(rerun, input.result())) {
            return new ReviewOpinion(Verdict.FAILED, null,
                    List.of("复核结果与给定结果不一致"), "检查结果是否来自这条 SQL");
        }
        if (rerun.isEmpty()) {
            return new ReviewOpinion(Verdict.FAILED, null, List.of("结果为空，无法支持任何结论"), "补充数据或调整口径");
        }

        String prompt = """
                原始问题：%s
                指标口径：%s
                SQL：%s
                查询结果（列 %s，共 %d 行）：
                %s
                """.formatted(
                input.question(),
                input.metric() == null ? "（未指定）"
                        : input.metric().name() + " = " + input.metric().expression()
                        + "，强制过滤 " + input.metric().requiredFilters(),
                input.sql(),
                rerun.columns(),
                rerun.rowCount(),
                renderRows(rerun));

        String answer = client.complete(SYSTEM_PROMPT, prompt);
        StructuredConclusion structured = ConclusionParser.parse(answer, input.metric());
        int formatRetries = 0;
        String lastAnswer = answer;
        // 一次格式抖动不应该让整条复核失效，但也不能无限重试：上限是常量 1。
        // 每次重试都把解析错误原文交给模型，否则它只会用同样的方式再错一次。
        while (structured == null && formatRetries < MAX_FORMAT_RETRIES) {
            formatRetries++;
            lastAnswer = client.complete(SYSTEM_PROMPT, remediationPrompt(prompt, lastAnswer));
            structured = ConclusionParser.parse(lastAnswer, input.metric());
        }
        if (structured == null) {
            // 解析失败时保留原文，结构化结论为 null：上层据此判 PARTIAL，
            // 而不是拿草稿字段补齐。也不放宽解析器去猜数值：
            // 把「约 12%」猜成 12 正是最危险的失败。
            return new ReviewOpinion(Verdict.PARTIAL, firstLine(lastAnswer),
                    List.of("复核输出无法解析为结构化结论（已重试 " + formatRetries + " 次）",
                            "原文：" + abbreviate(lastAnswer)),
                    "要求复核按 JSON 格式重新输出");
        }
        List<String> reasons = new ArrayList<>();
        reasons.add("结果可复算");
        if (formatRetries > 0) {
            // 记录重试事实：否则无法区分「模型不稳定」与「解析器太严」。
            reasons.add("review_format_retry=" + formatRetries);
        }
        if (input.metric() != null && structured.metricName() != null
                && !input.metric().name().equals(structured.metricName())) {
            reasons.add("复核给出的口径名与请求不一致：" + structured.metricName());
        }
        return new ReviewOpinion(Verdict.PASSED, structured.displayText(), reasons, "可进入报告", structured);
    }

    /**
     * 修正提示：带上失败原文与错误说明，要求只输出 JSON。
     *
     * @param originalPrompt 原始材料
     * @param failedAnswer 上一次不可解析的输出
     * @return 修正提示
     */
    private String remediationPrompt(String originalPrompt, String failedAnswer) {
        return originalPrompt + """

                你上一条回答无法被解析为要求的 JSON 对象。上一条回答是：
                <failed>
                %s
                </failed>

                请只输出一个 JSON 对象，字段为 metricName、values、dimensions、assertion、conclusion。
                values 必须是对象，键是结果列名，值是数字（不要百分号、不要「约」、不要区间）。
                不要输出解释、不要用代码块包裹。
                """.formatted(abbreviate(failedAnswer));
    }

    private String firstLine(String answer) {
        return answer == null ? "" : answer.lines().filter(line -> !line.isBlank()).findFirst().orElse("");
    }

    private String abbreviate(String answer) {
        String text = answer == null ? "" : answer.strip();
        return text.length() <= 200 ? text : text.substring(0, 200) + "…";
    }

    private String renderRows(QueryResult result) {
        StringBuilder builder = new StringBuilder();
        int limit = Math.min(result.rowCount(), 20);
        for (int i = 0; i < limit; i++) {
            builder.append(result.rows().get(i).values()).append('\n');
        }
        if (result.rowCount() > limit) {
            builder.append("... 其余 ").append(result.rowCount() - limit).append(" 行省略\n");
        }
        return builder.toString();
    }

    private boolean sameData(QueryResult left, QueryResult right) {
        if (right == null) {
            return false;
        }
        if (!left.columns().equals(right.columns()) || left.rowCount() != right.rowCount()) {
            return false;
        }
        for (int i = 0; i < left.rowCount(); i++) {
            if (!left.rows().get(i).values().equals(right.rows().get(i).values())) {
                return false;
            }
        }
        return true;
    }
}
