package com.example.dataagent.feedback.approval;

import java.util.List;

/**
 * 补丁审批记录：带幂等键、状态轨迹与审批/撤销原因。
 *
 * <p>为什么保留状态轨迹：撤销与批准都必须可事后追溯，
 * 否则无法解释某条规则为何在某个时间点开始或停止生效。
 *
 * @param idempotencyKey 幂等键
 * @param description 补充内容
 * @param status 当前状态
 * @param reviewer 审批人；未审批时为空
 * @param reason 撤销或拒绝原因；无原因时为空
 * @param history 状态轨迹
 */
public record PatchApprovalRecord(
        PatchIdempotencyKey idempotencyKey,
        String description,
        PatchStatus status,
        String reviewer,
        String reason,
        List<String> history) {

    public PatchApprovalRecord {
        if (idempotencyKey == null) {
            throw new IllegalArgumentException("幂等键不能为空");
        }
        if (status == null) {
            throw new IllegalArgumentException("状态不能为空");
        }
        reviewer = reviewer == null ? "" : reviewer;
        reason = reason == null ? "" : reason;
        history = history == null ? List.of() : List.copyOf(history);
    }

    /** 是否进入生效规则集合。 */
    public boolean effective() {
        return status == PatchStatus.APPROVED;
    }

    /** 追加一条状态轨迹事件。 */
    public PatchApprovalRecord withEvent(String event) {
        java.util.List<String> next = new java.util.ArrayList<>(history);
        next.add(event);
        return new PatchApprovalRecord(idempotencyKey, description, status, reviewer, reason, next);
    }
}
