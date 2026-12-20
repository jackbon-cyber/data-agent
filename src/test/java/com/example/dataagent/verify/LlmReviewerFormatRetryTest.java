package com.example.dataagent.verify;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.example.dataagent.demo.DemoData;
import com.example.dataagent.generate.QueryExecutor;
import com.example.dataagent.generate.QueryResult;
import com.example.dataagent.llm.ChatClient;
import com.example.dataagent.llm.LlmConfig;
import com.example.dataagent.semantic.MetricDefinition;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * 复核模型的格式失败必须重试一次，而不是直接当成「部分通过」。
 *
 * <p>为什么重要：格式抖动与「真的只部分通过」是两件事，
 * 混为一谈会让复核的结论失去意义，也让一次解析失败白白浪费整条复核。
 */
class LlmReviewerFormatRetryTest {

    /** 按顺序返回预置回答，并记录每次收到的提示。 */
    private static final class ScriptedChatClient extends ChatClient {
        private final List<String> answers;
        private final List<String> prompts = new ArrayList<>();
        private int calls;

        private ScriptedChatClient(List<String> answers) {
            super(new LlmConfig("http://localhost:1", "test-key", "test-model"));
            this.answers = answers;
        }

        @Override
        public String complete(String systemPrompt, String userPrompt) {
            prompts.add(userPrompt);
            String answer = answers.get(Math.min(calls, answers.size() - 1));
            calls++;
            return answer;
        }
    }

    private static final String GOOD_JSON = """
            {"metricName":"有效点击率","values":{"ctr":0.1234},
             "dimensions":{"category":"快餐"},"assertion":"EQUALS","conclusion":"快餐品类有效点击率为 0.1234"}
            """;

    private static final String PROSE = "大约 12% 的用户点击了，看起来还不错。";

    private final QueryExecutor executor = new QueryExecutor(DemoData.create());

    private BlindReviewInput input() {
        QueryResult result = executor.execute(
                "select category, sum(click_uv) as ctr from search_event"
                        + " where is_test_account = 0 group by category");
        MetricDefinition metric = new MetricDefinition("有效点击率", "click_uv / exposure_uv",
                List.of("is_test_account = 0"), List.of("category"));
        String sql = "select category, sum(click_uv) as ctr from search_event"
                + " where is_test_account = 0 group by category";
        return new BlindReviewInput("各品类有效点击率", metric, sql, result);
    }

    @Test
    void firstFormatFailureThenSuccessIsNotPartial() {
        ScriptedChatClient client = new ScriptedChatClient(List.of(PROSE, GOOD_JSON));
        LlmReviewer reviewer = new LlmReviewer(client, executor);

        ReviewOpinion opinion = reviewer.review(input());

        assertEquals(Verdict.PASSED, opinion.verdict(), "第二次成功就不该判为部分通过");
        assertNotNull(opinion.structured());
        assertTrue(opinion.reasons().stream().anyMatch(r -> r.contains("review_format_retry=1")),
                "必须记录发生过重试：" + opinion.reasons());
        assertEquals(2, client.calls, "只应重试一次");
    }

    @Test
    void retryPromptCarriesTheParseFailureAndTheFailedAnswer() {
        ScriptedChatClient client = new ScriptedChatClient(List.of(PROSE, GOOD_JSON));
        new LlmReviewer(client, executor).review(input());

        String retryPrompt = client.prompts.get(1);
        assertTrue(retryPrompt.contains("无法被解析"), retryPrompt);
        assertTrue(retryPrompt.contains("12%"), "必须把失败原文回灌给模型：" + retryPrompt);
    }

    @Test
    void twoFailuresEndAsPartialWithExplicitReason() {
        ScriptedChatClient client = new ScriptedChatClient(List.of(PROSE, PROSE));
        LlmReviewer reviewer = new LlmReviewer(client, executor);

        ReviewOpinion opinion = reviewer.review(input());

        assertEquals(Verdict.PARTIAL, opinion.verdict());
        assertTrue(opinion.reasons().stream().anyMatch(r -> r.contains("无法解析为结构化结论")),
                opinion.reasons().toString());
        assertEquals(2, client.calls, "最多调用两次，不得无限重试");
    }

    @Test
    void proseIsNeverParsedIntoNumbers() {
        // 反证：放宽解析器去猜「12%」正是最危险的失败。
        ScriptedChatClient client = new ScriptedChatClient(List.of(PROSE, PROSE));
        ReviewOpinion opinion = new LlmReviewer(client, executor).review(input());
        assertEquals(null, opinion.structured(), "不得从散文里猜出结构化结论");
        assertFalse(opinion.reasons().isEmpty());
    }
}
