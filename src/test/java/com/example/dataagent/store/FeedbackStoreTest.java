package com.example.dataagent.store;

import static org.junit.jupiter.api.Assertions.assertEquals;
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
}
