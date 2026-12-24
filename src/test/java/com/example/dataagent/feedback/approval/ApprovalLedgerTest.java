package com.example.dataagent.feedback.approval;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.example.dataagent.store.FeedbackStore;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** 补丁审批与幂等治理：happy path 与重复、未批准、撤销失败路径。 */
class ApprovalLedgerTest {

    private final ApprovalLedger ledger = new ApprovalLedger();

    @Test
    void duplicateFailureCreatesOnlyOnePendingPatch() {
        PatchIdempotencyKey key = new PatchIdempotencyKey("t1", "C1", "metric");
        PatchApprovalRecord first = ledger.submit("t1", "C1", "metric", "补充过滤规则");
        PatchApprovalRecord second = ledger.submit("t1", "C1", "metric", "补充过滤规则");

        assertEquals(first.idempotencyKey(), second.idempotencyKey());
        assertEquals(1, ledger.records().size());
        assertEquals(PatchStatus.PENDING, first.status());
        assertTrue(ledger.effectiveDescriptions().isEmpty());
    }

    @Test
    void differentFailureCategoriesProduceIndependentPatches() {
        ledger.submit("t1", "C1", "metric", "口径过滤");
        ledger.submit("t1", "C1", "template", "模板聚合");
        assertEquals(2, ledger.records().size());
    }

    @Test
    void approvedPatchBecomesEffectiveAndRevocationRemovesIt() {
        PatchApprovalRecord submitted = ledger.submit("t1", "C2", "gate", "补门禁");
        assertFalse(ledger.effectiveDescriptions().contains("补门禁"));

        ledger.approve(submitted.idempotencyKey(), "approver-a");
        assertEquals(List.of("补门禁"), ledger.effectiveDescriptions());
        assertEquals("approver-a", ledger.record(submitted.idempotencyKey()).orElseThrow().reviewer());

        // 重复回流已批准补丁不得降级为待审。
        PatchApprovalRecord reSubmitted = ledger.submit("t1", "C2", "gate", "补门禁");
        assertEquals(PatchStatus.APPROVED, reSubmitted.status());

        ledger.revoke(submitted.idempotencyKey(), "误判撤销");
        assertTrue(ledger.effectiveDescriptions().isEmpty());
        assertEquals(PatchStatus.REVOKED, ledger.record(submitted.idempotencyKey()).orElseThrow().status());
        assertEquals("误判撤销", ledger.record(submitted.idempotencyKey()).orElseThrow().reason());
    }

    @Test
    void rejectingPendingPatchKeepsTraceabilityAndBlocksEffectiveness() {
        PatchApprovalRecord submitted = ledger.submit("t1", "C4", "gate", "误判补丁");
        PatchApprovalRecord rejected = ledger.reject(submitted.idempotencyKey(), "误判");

        assertEquals(PatchStatus.REJECTED, rejected.status());
        assertEquals("误判", rejected.reason());
        assertTrue(ledger.effectiveDescriptions().isEmpty());
        assertThrows(IllegalStateException.class,
                () -> ledger.approve(submitted.idempotencyKey(), "approver-a"));
    }

    @Test
    void approvingUnknownPatchIsRejected() {
        assertThrows(IllegalArgumentException.class,
                () -> ledger.approve(new PatchIdempotencyKey("t1", "MISSING", "gate"), "approver-a"));
    }

    @Test
    void persistentLedgerSurvivesRestartWithHistory(@TempDir Path dir) {
        Path file = dir.resolve("feedback");
        ApprovalLedger first = new ApprovalLedger(new FeedbackStore(file));
        PatchApprovalRecord submitted = first.submit("t9", "C9", "gate", "补门禁规则");
        first.approve(submitted.idempotencyKey(), "reviewer-a");

        ApprovalLedger reopened = new ApprovalLedger(new FeedbackStore(file));
        PatchApprovalRecord restored =
                reopened.record(new PatchIdempotencyKey("t9", "C9", "gate")).orElseThrow();
        assertEquals(PatchStatus.APPROVED, restored.status());
        assertEquals("reviewer-a", restored.reviewer());
        assertTrue(restored.history().toString().contains("APPROVED:reviewer-a"));
        assertEquals(List.of("补门禁规则"), reopened.effectiveDescriptions());

        // 重启后继续拒绝/撤销仍落库：撤销已批准补丁后再次重启应保持 REVOKED。
        reopened.revoke(restored.idempotencyKey(), "口径变更");
        ApprovalLedger again = new ApprovalLedger(new FeedbackStore(file));
        assertEquals(PatchStatus.REVOKED,
                again.record(restored.idempotencyKey()).orElseThrow().status());
        assertTrue(again.effectiveDescriptions().isEmpty());
    }

    @Test
    void revokingPendingPatchIsRejected() {
        PatchApprovalRecord submitted = ledger.submit("t1", "C3", "gate", "未审补丁");
        assertThrows(IllegalStateException.class,
                () -> ledger.revoke(submitted.idempotencyKey(), "无理由撤销"));
    }
}
