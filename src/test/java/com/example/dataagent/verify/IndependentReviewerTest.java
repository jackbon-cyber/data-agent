package com.example.dataagent.verify;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

import com.example.dataagent.demo.DemoData;
import com.example.dataagent.generate.QueryExecutor;
import com.example.dataagent.generate.QueryResult;
import com.example.dataagent.semantic.MetricDefinition;
import java.util.List;
import org.junit.jupiter.api.Test;

class IndependentReviewerTest {

    private final QueryExecutor executor = new QueryExecutor(DemoData.create());
    private final IndependentReviewer reviewer = new IndependentReviewer(executor);
    private final MetricDefinition metric = new MetricDefinition(
            "有效点击率", "click_uv / exposure_uv", List.of("is_test_account = 0"), List.of("品类"));

    private BlindReviewInput input(String sql, QueryResult result) {
        return new BlindReviewInput("有效点击率为什么下降", metric, sql, result);
    }

    @Test
    void matchingDataPasses() {
        String sql = "select count(*) as c from search_event where is_test_account = 0";
        QueryResult result = executor.execute(sql);
        ReviewOpinion opinion = reviewer.review(input(sql, result));
        assertEquals(Verdict.PASSED, opinion.verdict());
        // 离线与在线必须同语义：结构化结论不能只有在线复核才有。
        assertNotNull(opinion.structured(), "离线复核也必须产出结构化结论");
        assertEquals("有效点击率", opinion.structured().metricName());
    }

    @Test
    void wrongResultFails() {
        // 给定结果与真实执行不一致，说明结果不是这条 SQL 产生的。
        String sql = "select count(*) as c from search_event where is_test_account = 0";
        QueryResult tampered = new QueryResult(List.of("c"), List.of(), 1, null);
        assertEquals(Verdict.FAILED, reviewer.review(input(sql, tampered)).verdict());
    }

    @Test
    void brokenSqlFails() {
        assertEquals(Verdict.FAILED,
                reviewer.review(input("select 1 from missing_table", null)).verdict());
    }

    @Test
    void blankSqlFails() {
        assertEquals(Verdict.FAILED, reviewer.review(input("  ", null)).verdict());
    }

    @Test
    void emptyResultFails() {
        String sql = "select count(*) as c from search_event where category = '不存在'";
        QueryResult result = executor.execute(sql);
        // count(*) 永远一行，改成真正查空的语句
        String emptySql = "select * from search_event where category = '不存在'";
        QueryResult empty = executor.execute(emptySql);
        assertEquals(0, empty.rowCount());
        assertEquals(Verdict.FAILED, reviewer.review(input(emptySql, empty)).verdict());
        assertEquals(1, result.rowCount());
    }

    @Test
    void reviewDoesNotSeeDraftConclusion() {
        // 隔离是类型层面的：BlindReviewInput 没有结论字段。
        long fields = BlindReviewInput.class.getRecordComponents().length;
        assertEquals(4, fields);
        for (var component : BlindReviewInput.class.getRecordComponents()) {
            assertNotEquals("draftConclusion", component.getName());
            assertNotEquals("reasoning", component.getName());
        }
    }
}
