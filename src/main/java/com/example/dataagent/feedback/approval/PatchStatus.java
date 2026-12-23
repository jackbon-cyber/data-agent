package com.example.dataagent.feedback.approval;

/** 规则补丁审批状态：只有 APPROVED 才进入生效集合。 */
public enum PatchStatus {
    /** 待审批，不生效。 */
    PENDING,
    /** 已批准，生效。 */
    APPROVED,
    /** 已拒绝，不生效。 */
    REJECTED,
    /** 已撤销，回到失效状态并保留追溯。 */
    REVOKED
}
