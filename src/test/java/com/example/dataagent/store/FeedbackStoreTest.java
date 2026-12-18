package com.example.dataagent.store;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.example.dataagent.feedback.CaseRecord;
import com.example.dataagent.feedback.RulePatch;
import com.example.dataagent.verify.Verdict;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class FeedbackStoreTest {

    @Test
    void casesSurviveRestart(@TempDir Path dir) {
        // 关键：重启后错题还在，否则「回流」从未发生。
        Path file = dir.resolve("feedback");
        new FeedbackStore(file).saveCase(
                new CaseRecord("问", "sql", Verdict.PARTIAL, List.of("夸大"), "prompt"));

        FeedbackStore reopened = new FeedbackStore(file);
        List<CaseRecord> cases = reopened.loadCases();
        assertEquals(1, cases.size());
        assertEquals(Verdict.PARTIAL, cases.get(0).verdict());
        assertEquals(List.of("夸大"), cases.get(0).reasons());
    }

    @Test
    void unapprovedPatchIsNotLoaded(@TempDir Path dir) {
        FeedbackStore store = new FeedbackStore(dir.resolve("feedback"));
        store.savePatch(RulePatch.pending("metric", "补过滤", "某次失败"));
        assertTrue(store.loadApprovedPatches().isEmpty());
    }

    @Test
    void approvingMakesPatchEffective(@TempDir Path dir) {
        FeedbackStore store = new FeedbackStore(dir.resolve("feedback"));
        store.savePatch(RulePatch.pending("metric", "补过滤", "某次失败"));
        assertTrue(store.approvePatch(1));
        assertEquals(1, store.loadApprovedPatches().size());
    }

    @Test
    void allPatchesAreListedWithState(@TempDir Path dir) {
        // 审批界面必须能区分「待审批」与「已批准」。
        FeedbackStore store = new FeedbackStore(dir.resolve("feedback"));
        store.savePatch(RulePatch.pending("metric", "补过滤", "失败 A"));
        store.savePatch(RulePatch.pending("gate", "加校验", "失败 B"));
        store.approvePatch(1);

        List<FeedbackStore.PatchRow> rows = store.loadAllPatches();
        assertEquals(2, rows.size());
        assertEquals(1, rows.stream().filter(FeedbackStore.PatchRow::approved).count());
        assertEquals(1, rows.stream().filter(row -> !row.approved()).count());
    }

    @Test
    void rejectRemovesPendingButNotApproved(@TempDir Path dir) {
        // 已批准的规则不能被悄悄删掉。
        FeedbackStore store = new FeedbackStore(dir.resolve("feedback"));
        store.savePatch(RulePatch.pending("metric", "待审", "失败 A"));
        store.savePatch(RulePatch.pending("metric", "已批", "失败 B"));
        store.approvePatch(2);

        assertTrue(store.rejectPatch(1));
        assertFalse(store.rejectPatch(2));
        assertEquals(1, store.loadAllPatches().size());
        assertEquals(1, store.loadApprovedPatches().size());
    }

    @Test
    void rejectedPatchStaysRejectedAfterRestart(@TempDir Path dir) {
        Path file = dir.resolve("feedback");
        FeedbackStore store = new FeedbackStore(file);
        store.savePatch(RulePatch.pending("metric", "待审", "失败 A"));
        store.rejectPatch(1);

        FeedbackStore reopened = new FeedbackStore(file);
        assertTrue(reopened.loadAllPatches().isEmpty());
    }
}
