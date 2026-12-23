package com.example.dataagent.policy;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import org.junit.jupiter.api.Test;

/** 共享 AST 数据访问策略：happy path 与多条失败路径。 */
class AstDataAccessPolicyTest {

    private final AstDataAccessPolicy policy = new AstDataAccessPolicy();
    private static final List<String> FILTERS = List.of("is_test_account = 0");

    @Test
    void compliantSelectPassesWithAliasAndCaseVariation() {
        PolicyDecision decision = policy.check(
                "SELECT o.click_uv FROM search_event AS o WHERE O.IS_TEST_ACCOUNT = 0", FILTERS);
        assertTrue(decision.allowed(), String.valueOf(decision.reasons()));
    }

    @Test
    void multipleStatementsAreRejected() {
        PolicyDecision decision = policy.check("select 1; drop table search_event", FILTERS);
        assertFalse(decision.allowed());
        assertTrue(decision.violations().contains(PolicyViolation.MULTIPLE_STATEMENTS));
    }

    @Test
    void writeStatementIsRejected() {
        PolicyDecision decision = policy.check("delete from search_event", FILTERS);
        assertFalse(decision.allowed());
        assertTrue(decision.violations().contains(PolicyViolation.NON_QUERY_STATEMENT));
    }

    @Test
    void filterOnlyInCommentDoesNotCount() {
        PolicyDecision decision = policy.check(
                "select click_uv from search_event -- is_test_account = 0", FILTERS);
        assertFalse(decision.allowed());
        assertTrue(decision.violations().contains(PolicyViolation.MISSING_REQUIRED_FILTER));
    }

    @Test
    void filterInSubqueryCountsWhenItConstrainsResult() {
        PolicyDecision decision = policy.check(
                "select s.click_uv from (select click_uv from search_event where is_test_account = 0) s",
                FILTERS);
        assertTrue(decision.allowed(), String.valueOf(decision.reasons()));
    }

    @Test
    void resourceLimitIsEnforcedBeforeExecution() {
        String sql = "select * from t1 join t2 on t1.id = t2.id join t3 on t2.id = t3.id";
        PolicyDecision decision = new AstDataAccessPolicy(2).check(sql, List.of());
        assertFalse(decision.allowed());
        assertTrue(decision.violations().contains(PolicyViolation.RESOURCE_LIMIT_EXCEEDED));
        assertTrue(decision.reasons().stream().anyMatch(r -> r.contains("资源上限")));
    }

    @Test
    void emptySqlIsRejected() {
        PolicyDecision decision = policy.check(null, FILTERS);
        assertFalse(decision.allowed());
        assertEquals(List.of(PolicyViolation.INCOMPLETE_ARTIFACT), decision.violations());
    }
}
