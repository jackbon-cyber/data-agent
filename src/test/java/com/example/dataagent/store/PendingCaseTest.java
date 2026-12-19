package com.example.dataagent.store;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;
import org.junit.jupiter.api.Test;

/**
 * 待审用例：批准之前不得计分。
 *
 * <p>为什么：自动回流的用例如果是错的，直接计入通过率会让分数越来越不可信。
 */
class PendingCaseTest {

    private final Path dir = Path.of("target", "pending-case-test",
            java.util.UUID.randomUUID().toString());

    @Test
    void pendingCaseIsNotApprovedByDefault() {
        FeedbackStore store = new FeedbackStore(dir.resolve("feedback"));
        store.savePendingCase("acme", new FeedbackStore.PendingCase(
                0, "有效点击率为什么下降", "有效点击率", "search_event", "category", "FAILED", false));

        assertEquals(1, store.loadPendingCases("acme").size());
        assertFalse(store.loadPendingCases("acme").get(0).approved());
        assertTrue(store.loadApprovedCases("acme").isEmpty(), "未批准不得计分");
    }

    @Test
    void approvalMakesItCount() {
        FeedbackStore store = new FeedbackStore(dir.resolve("feedback"));
        store.savePendingCase("acme", new FeedbackStore.PendingCase(
                0, "q", "m", "t", null, "FAILED", false));
        long id = store.loadPendingCases("acme").get(0).id();

        assertTrue(store.approvePendingCase("acme", id));
        assertEquals(1, store.loadApprovedCases("acme").size());
    }

    @Test
    void otherTenantCannotApprove() {
        // 审批也必须校验租户，否则任何租户都能改别人的用例集。
        FeedbackStore store = new FeedbackStore(dir.resolve("feedback"));
        store.savePendingCase("acme", new FeedbackStore.PendingCase(0, "q", "m", "t", null, "FAILED", false));
        long id = store.loadPendingCases("acme").get(0).id();

        assertFalse(store.approvePendingCase("globex", id));
        assertTrue(store.loadApprovedCases("acme").isEmpty());
    }
}
