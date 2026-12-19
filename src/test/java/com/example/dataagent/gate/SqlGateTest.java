package com.example.dataagent.gate;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.example.dataagent.generate.AnalysisArtifact;
import com.example.dataagent.generate.QueryResult;
import com.example.dataagent.generate.ResultRow;
import com.example.dataagent.semantic.MetricDefinition;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/**
 * 门禁分两段：执行前只看 SQL，执行后只看结果。
 *
 * <p>为什么必须分段：强制过滤缺失应当在执行之前拦下，
 * 而空结果只有执行之后才知道。
 */
class SqlGateTest {

    private final SqlGate gate = new SqlGate();
    private final MetricDefinition metric = new MetricDefinition(
            "有效点击率", "click_uv / exposure_uv", List.of("is_test_account = 0"), List.of("品类"));

    private AnalysisArtifact artifact(String sql, QueryResult result) {
        return new AnalysisArtifact("有效点击率为什么下降", sql, result, List.of("search_event"), "草稿");
    }

    private QueryResult oneRow() {
        Map<String, Object> values = new LinkedHashMap<>();
        values.put("rate", 0.12);
        return new QueryResult(List.of("rate"), List.of(new ResultRow(values)), 5, null);
    }

    // ---------- 执行前 ----------

    @Test
    void compliantSqlPassesBeforeExecution() {
        assertTrue(gate.checkBeforeExecution(
                "select click_uv / exposure_uv from search_event where is_test_account = 0", metric).passed());
    }

    @Test
    void missingRequiredFilterIsRejectedBeforeExecution() {
        GateResult result = gate.checkBeforeExecution("select click_uv from search_event", metric);
        assertFalse(result.passed());
        assertTrue(result.issues().contains(GateIssue.MISSING_REQUIRED_FILTER));
        assertTrue(result.reasons().stream().anyMatch(r -> r.contains("is_test_account")));
    }

    @Test
    void filterOnlyInCommentIsRejected() {
        GateResult result = gate.checkBeforeExecution(
                "select click_uv from search_event -- is_test_account = 0", metric);
        assertFalse(result.passed());
        assertTrue(result.issues().contains(GateIssue.MISSING_REQUIRED_FILTER));
    }

    @Test
    void nonQueryStatementIsRejectedBeforeExecution() {
        GateResult result = gate.checkBeforeExecution("delete from search_event", metric);
        assertFalse(result.passed());
        assertTrue(result.issues().contains(GateIssue.NON_QUERY_STATEMENT));
    }

    @Test
    void multipleStatementsAreRejectedBeforeExecution() {
        GateResult result = gate.checkBeforeExecution("select 1; drop table search_event", metric);
        assertFalse(result.passed());
        assertTrue(result.issues().contains(GateIssue.MULTIPLE_STATEMENTS));
    }

    @Test
    void unparsableSqlIsRejected() {
        GateResult result = gate.checkBeforeExecution("selec from where", metric);
        assertFalse(result.passed());
        assertTrue(result.issues().contains(GateIssue.UNPARSABLE_SQL));
    }

    @Test
    void missingSqlIsRejected() {
        GateResult result = gate.checkBeforeExecution(null, metric);
        assertFalse(result.passed());
        assertTrue(result.issues().contains(GateIssue.INCOMPLETE_ARTIFACT));
    }

    @Test
    void failureCarriesConcreteReason() {
        // 只给布尔等于把问题丢回去让人猜。
        GateResult result = gate.checkBeforeExecution("selec from where", metric);
        assertFalse(result.reasons().isEmpty());
    }

    // ---------- 执行后 ----------

    @Test
    void successfulResultPassesAfterExecution() {
        assertTrue(gate.checkAfterExecution(oneRow()).passed());
    }

    @Test
    void emptyResultIsRejectedAfterExecution() {
        // 查空最危险：模型会对着零行数据写出合理结论。
        QueryResult empty = new QueryResult(List.of("rate"), List.of(), 5, null);
        GateResult result = gate.checkAfterExecution(empty);
        assertFalse(result.passed());
        assertTrue(result.issues().contains(GateIssue.EMPTY_RESULT));
    }

    @Test
    void executionFailureIsRejectedAfterExecution() {
        QueryResult failed = new QueryResult(List.of(), List.of(), 5, "表不存在");
        GateResult result = gate.checkAfterExecution(failed);
        assertFalse(result.passed());
        assertTrue(result.issues().contains(GateIssue.EXECUTION_FAILED));
    }

    @Test
    void truncatedResultIsRejectedAfterExecution() {
        // 被截断的数据看起来完全正常，必须显式判失败。
        QueryResult truncated = new QueryResult(List.of("rate"), List.of(new ResultRow(new LinkedHashMap<>())),
                5, null, true);
        GateResult result = gate.checkAfterExecution(truncated);
        assertFalse(result.passed());
        assertTrue(result.issues().contains(GateIssue.ROW_LIMIT_EXCEEDED));
    }

    @Test
    void combinedCheckStillWorksForArtifact() {
        GateResult result = gate.check(
                artifact("select click_uv from search_event", oneRow()), metric);
        assertFalse(result.passed());
        assertTrue(result.issues().contains(GateIssue.MISSING_REQUIRED_FILTER));
    }

    @Test
    void combinedCheckPassesOnCompliantArtifact() {
        GateResult result = gate.check(
                artifact("select click_uv / exposure_uv from search_event where is_test_account = 0", oneRow()),
                metric);
        assertTrue(result.passed(), String.valueOf(result.reasons()));
    }
}
