package com.example.dataagent.feedback;

import com.example.dataagent.eval.BaselineEvaluator;
import com.example.dataagent.feedback.approval.ApprovalLedger;
import com.example.dataagent.store.FeedbackStore;
import com.example.dataagent.verify.Verdict;
import java.util.ArrayList;
import java.util.List;

/**
 * 把评测失败自动回流：错题入库，并生成待审批的规则补充。
 *
 * <p>为什么自动化这一步：手动整理错题的代价高，实际结果是没人整理，
 * 「回流」就成了 PPT 上的词。自动登记之后，人工只需要审批。
 *
 * <p>为什么规则必须待审批：一条误判的错题若直接改口径，
 * 会污染后续所有生成。审批账本以幂等键守住「未批准不生效」。
 */
public class FeedbackLoop {

    private final FeedbackStore store;
    private final ApprovalLedger ledger;

    /** 兼容旧调用：使用独立审批账本。 */
    public FeedbackLoop(FeedbackStore store) {
        this(store, new ApprovalLedger());
    }

    /**
     * 注入共享审批账本，便于多个评测/回流入口共用同一生效集合与幂等键。
     *
     * @param store 错题持久化存储
     * @param ledger 审批账本；不可为空
     */
    public FeedbackLoop(FeedbackStore store, ApprovalLedger ledger) {
        if (store == null || ledger == null) {
            throw new IllegalArgumentException("存储与审批账本均不能为空");
        }
        this.store = store;
        this.ledger = ledger;
    }

    /** 审批账本，供审批与撤销操作使用。 */
    public ApprovalLedger approvalLedger() {
        return ledger;
    }

    /** 一次回流的结果。 */
    public record Outcome(int casesSaved, List<RulePatch> patches) {
    }

    /**
     * 处理一份评测报告。
     *
     * @param tenant 租户
     * @param report 评测报告
     * @return 入库的错题数与生成的规则补充
     */
    public Outcome absorb(String tenant, BaselineEvaluator.Report report) {
        int saved = 0;
        List<RulePatch> patches = new ArrayList<>();
        for (BaselineEvaluator.CaseOutcome outcome : report.outcomes()) {
            if (outcome.passed()) {
                continue;
            }
            String category = categorize(outcome);
            String description = describe(category, outcome);
            // 先过幂等审批账本：重复回流同一失败不会重复建单，也不会降级已批准补丁。
            ledger.submit(tenant, outcome.id(), category, description);
            CaseRecord record = new CaseRecord(
                    outcome.id() + "：" + report.model(),
                    outcome.sql(),
                    // 未通过门禁视为失败；门禁通过但没达标视为部分通过。
                    outcome.gatePassed() ? Verdict.PARTIAL : Verdict.FAILED,
                    outcome.reasons(),
                    category);
            store.saveCase(tenant, record);
            saved++;

            RulePatch patch = RulePatch.pending(category, description, outcome.id());
            store.savePatch(tenant, patch);
            patches.add(patch);

            // 同一失败同时登记为待审用例：批准前不参与通过率。
            store.savePendingCase(tenant, new FeedbackStore.PendingCase(
                    0, outcome.id(), null, null, null, "FAILED", false));
        }
        return new Outcome(saved, patches);
    }

    private String categorize(BaselineEvaluator.CaseOutcome outcome) {
        String joined = String.join(" ", outcome.reasons());
        if (joined.contains("强制过滤") || joined.contains("is_test_account")) {
            return "metric";
        }
        if (joined.contains("缺少片段")) {
            return "template";
        }
        return "gate";
    }

    private String describe(String category, BaselineEvaluator.CaseOutcome outcome) {
        return switch (category) {
            case "metric" -> "检查口径的强制过滤是否被正确带入生成提示：" + outcome.id();
            case "template" -> "检查模板是否遗漏必要的聚合或分组：" + outcome.id();
            default -> "检查门禁规则是否覆盖该失败模式：" + outcome.id();
        };
    }
}
