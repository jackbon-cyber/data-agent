package com.example.dataagent.feedback;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.example.dataagent.verify.Verdict;
import java.util.List;
import org.junit.jupiter.api.Test;

class EvaluationSetTest {

    private CaseRecord pass() {
        return new CaseRecord("问", "sql", Verdict.PASSED, List.of(), "none");
    }

    private CaseRecord fail() {
        return new CaseRecord("问", "sql", Verdict.FAILED, List.of("口径错"), "metric");
    }

    @Test
    void failureCountOnlyCountsNonPassed() {
        EvaluationSet set = new EvaluationSet();
        set.add(pass());
        set.add(fail());
        assertEquals(1, set.failureCount());
    }

    @Test
    void partialIsStillFailure() {
        // 部分通过不能算通过，否则夸大结论会被放行。
        EvaluationSet set = new EvaluationSet();
        set.add(new CaseRecord("问", "sql", Verdict.PARTIAL, List.of("夸大"), "prompt"));
        assertEquals(1, set.failureCount());
    }

    @Test
    void emptySetHasZeroRate() {
        assertEquals(0.0, new EvaluationSet().passAtLeastOnce());
    }

    @Test
    void unstableCaseLowersBothRoundsRate() {
        EvaluationSet first = new EvaluationSet();
        first.add(pass());
        first.add(pass());
        EvaluationSet second = new EvaluationSet();
        second.add(pass());
        second.add(fail());

        assertEquals(1.0, first.passAtLeastOnce());
        // 能力上限高但生产不稳定，这正是要区分的。
        assertEquals(0.5, first.passBothRounds(first, second));
    }

    @Test
    void unapprovedPatchIsNotEffective() {
        RulePatch patch = RulePatch.pending("metric", "补充异常流量过滤", "有效点击率为什么下降");
        assertFalse(patch.effective());
        assertTrue(patch.approve().effective());
    }

    @Test
    void patchKeepsSourceTraceable() {
        RulePatch patch = RulePatch.pending("gate", "新增过滤校验", "某个失败提问");
        assertEquals("某个失败提问", patch.sourceFailure());
    }
}
