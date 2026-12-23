package com.example.dataagent.feedback;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.example.dataagent.eval.BaselineEvaluator;
import com.example.dataagent.feedback.approval.ApprovalLedger;
import com.example.dataagent.feedback.approval.PatchApprovalRecord;
import com.example.dataagent.feedback.approval.PatchIdempotencyKey;
import com.example.dataagent.feedback.approval.PatchStatus;
import com.example.dataagent.store.FeedbackStore;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** FeedbackLoop 委托审批账本后的幂等与兼容验证。 */
class FeedbackLoopApprovalDelegationTest {

    private BaselineEvaluator.Report failureReport(String id) {
        return new BaselineEvaluator.Report("model-v1", 1, 0, List.of(
                new BaselineEvaluator.CaseOutcome(id, false, "select 1", false, List.of("缺少强制过滤"))));
    }

    @Test
    void repeatedAbsorbDoesNotDuplicateEffectivePatches(@TempDir Path dir) {
        FeedbackStore store = new FeedbackStore(dir.resolve("feedback"));
        ApprovalLedger ledger = new ApprovalLedger();
        FeedbackLoop loop = new FeedbackLoop(store, ledger);

        loop.absorb("t1", failureReport("C1"));
        PatchApprovalRecord pending = ledger.record(new PatchIdempotencyKey("t1", "C1", "metric")).orElseThrow();
        assertEquals(PatchStatus.PENDING, pending.status());
        assertTrue(ledger.effectiveDescriptions().isEmpty());

        ledger.approve(new PatchIdempotencyKey("t1", "C1", "metric"), "reviewer-a");
        loop.absorb("t1", failureReport("C1"));

        assertEquals(1, ledger.records().size());
        assertEquals(PatchStatus.APPROVED,
                ledger.record(new PatchIdempotencyKey("t1", "C1", "metric")).orElseThrow().status());
        assertEquals(1, ledger.effectiveDescriptions().size());
    }

    @Test
    void defaultConstructorRemainsCompatible(@TempDir Path dir) {
        FeedbackLoop oldLoop = new FeedbackLoop(new FeedbackStore(dir.resolve("feedback")));
        assertEquals(1, oldLoop.absorb("t1", failureReport("C2")).patches().size());
    }
}
