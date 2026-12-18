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

class TenantIsolationTest {

    private FeedbackStore store(Path dir) {
        return new FeedbackStore(dir.resolve("feedback"));
    }

    @Test
    void casesAreInvisibleAcrossTenants(@TempDir Path dir) {
        // 隔离若只在入口校验身份，数据层仍能互读，那只是名义上的多租户。
        FeedbackStore store = store(dir);
        store.saveCase("acme", new CaseRecord("问 A", "sql", Verdict.FAILED, List.of("错"), "metric"));
        store.saveCase("globex", new CaseRecord("问 B", "sql", Verdict.FAILED, List.of("错"), "metric"));

        assertEquals(1, store.loadCases("acme").size());
        assertEquals("问 A", store.loadCases("acme").get(0).question());
        assertEquals(1, store.loadCases("globex").size());
        assertEquals("问 B", store.loadCases("globex").get(0).question());
    }

    @Test
    void patchesAreInvisibleAcrossTenants(@TempDir Path dir) {
        FeedbackStore store = store(dir);
        store.savePatch("acme", RulePatch.pending("metric", "A 的规则", "A"));
        store.savePatch("globex", RulePatch.pending("metric", "B 的规则", "B"));

        assertEquals(1, store.loadAllPatches("acme").size());
        assertEquals(1, store.loadAllPatches("globex").size());
        assertEquals("A 的规则", store.loadAllPatches("acme").get(0).description());
    }

    @Test
    void cannotApproveAnotherTenantsPatch(@TempDir Path dir) {
        // 这是最严重的越权：能批准别人的规则就能改别人的口径。
        FeedbackStore store = store(dir);
        store.savePatch("acme", RulePatch.pending("metric", "A 的规则", "A"));
        long id = store.loadAllPatches("acme").get(0).id();

        assertFalse(store.approvePatch("globex", id));
        assertTrue(store.loadApprovedPatches("acme").isEmpty());
        assertTrue(store.approvePatch("acme", id));
        assertEquals(1, store.loadApprovedPatches("acme").size());
    }

    @Test
    void cannotRejectAnotherTenantsPatch(@TempDir Path dir) {
        FeedbackStore store = store(dir);
        store.savePatch("acme", RulePatch.pending("metric", "A 的规则", "A"));
        long id = store.loadAllPatches("acme").get(0).id();

        assertFalse(store.rejectPatch("globex", id));
        assertEquals(1, store.loadAllPatches("acme").size());
    }

    @Test
    void approvedPatchesAreIsolated(@TempDir Path dir) {
        FeedbackStore store = store(dir);
        store.savePatch("acme", RulePatch.pending("metric", "A", "A"));
        long id = store.loadAllPatches("acme").get(0).id();
        store.approvePatch("acme", id);

        assertEquals(1, store.loadApprovedPatches("acme").size());
        assertTrue(store.loadApprovedPatches("globex").isEmpty());
    }
}
