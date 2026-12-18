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

    @Test
    void compliantQueryPasses() {
        GateResult result = gate.check(
                artifact("select click_uv / exposure_uv from search_event where is_test_account = 0", oneRow()), metric);
        assertTrue(result.passed());
    }

    @Test
    void emptyResultIsRejected() {
        // 查空是最危险的：模型会对着零行数据写出合理结论。
        QueryResult empty = new QueryResult(List.of("rate"), List.of(), 5, null);
        GateResult result = gate.check(
                artifact("select click_uv / exposure_uv from search_event where is_test_account = 0", empty), metric);
        assertFalse(result.passed());
        assertTrue(result.issues().contains(GateIssue.EMPTY_RESULT));
    }

    @Test
    void executionFailureIsRejected() {
        QueryResult failed = new QueryResult(List.of(), List.of(), 5, "表不存在");
        GateResult result = gate.check(
                artifact("select 1 from missing_table where is_test_account = 0", failed), metric);
        assertFalse(result.passed());
        assertTrue(result.issues().contains(GateIssue.EXECUTION_FAILED));
    }

    @Test
    void missingRequiredFilterIsRejected() {
        GateResult result = gate.check(artifact("select click_uv from search_event", oneRow()), metric);
        assertFalse(result.passed());
        assertTrue(result.issues().contains(GateIssue.MISSING_REQUIRED_FILTER));
        assertTrue(result.reasons().stream().anyMatch(r -> r.contains("is_test_account")));
    }

    @Test
    void filterOnlyInCommentIsRejected() {
        GateResult result = gate.check(
                artifact("select click_uv from search_event -- is_test_account = 0", oneRow()), metric);
        assertFalse(result.passed());
        assertTrue(result.issues().contains(GateIssue.MISSING_REQUIRED_FILTER));
    }

    @Test
    void unparsableSqlIsRejected() {
        GateResult result = gate.check(artifact("selec from where", oneRow()), metric);
        assertFalse(result.passed());
        assertTrue(result.issues().contains(GateIssue.UNPARSABLE_SQL));
    }

    @Test
    void missingSqlIsRejected() {
        GateResult result = gate.check(artifact(null, oneRow()), metric);
        assertFalse(result.passed());
        assertTrue(result.issues().contains(GateIssue.INCOMPLETE_ARTIFACT));
    }

    @Test
    void failureCarriesConcreteReason() {
        // 只给布尔等于把问题丢回去让人猜。
        GateResult result = gate.check(artifact("selec from where", oneRow()), metric);
        assertFalse(result.reasons().isEmpty());
        assertEquals(1, result.issues().size());
    }
}
