package com.example.dataagent.gate;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.example.dataagent.policy.DataAccessPolicy;
import com.example.dataagent.policy.PolicyDecision;
import com.example.dataagent.policy.PolicyViolation;
import com.example.dataagent.semantic.MetricDefinition;
import java.util.List;
import org.junit.jupiter.api.Test;

/** 门禁委托共享策略后，违规类别与原因必须一致且不破坏旧调用。 */
class SqlGatePolicyDelegationTest {

    private static final MetricDefinition METRIC = new MetricDefinition(
            "有效点击率", "click_uv / exposure_uv", List.of("is_test_account = 0"), List.of("品类"));

    @Test
    void gateDelegateMatchesSharedPolicyDecision() {
        DataAccessPolicy policy = (sql, filters) -> sql.contains("deny")
                ? PolicyDecision.deny(PolicyViolation.RESOURCE_LIMIT_EXCEEDED, "模拟超限")
                : PolicyDecision.pass();
        SqlGate gate = new SqlGate(policy);
        GateResult result = gate.checkBeforeExecution("select deny from t", METRIC);
        assertFalse(result.passed());
        assertEquals(List.of(GateIssue.RESOURCE_LIMIT_EXCEEDED), result.issues());
        assertEquals(List.of("模拟超限"), result.reasons());
    }

    @Test
    void defaultGateStillEnforcesRequiredFilters() {
        GateResult result = new SqlGate().checkBeforeExecution("select click_uv from search_event", METRIC);
        assertFalse(result.passed());
        assertTrue(result.issues().contains(GateIssue.MISSING_REQUIRED_FILTER));
    }
}
