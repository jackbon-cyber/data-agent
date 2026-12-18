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

    private static final String SYSTEM_PROMPT = """
            你是独立的复核者。你会收到：原始问题、指标口径、SQL、查询结果。
            你的职责：
            1. 判断这组数据能否回答该问题。
            2. 用一句话独立给出结论，只陈述数据支持的事实，给出具体数字。
            3. 不得臆测原因，不得夸大。
            输出格式：第一行 结论，第二行起 依据（每条一行）。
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
        List<String> lines = answer.lines().filter(line -> !line.isBlank()).toList();
        String conclusion = lines.isEmpty() ? "" : lines.get(0);
        List<String> reasons = new ArrayList<>();
        for (int i = 1; i < lines.size(); i++) {
            reasons.add(lines.get(i));
        }
        if (reasons.isEmpty()) {
            reasons.add("结果可复算");
        }
        return new ReviewOpinion(Verdict.PASSED, conclusion, reasons, "可进入报告");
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
