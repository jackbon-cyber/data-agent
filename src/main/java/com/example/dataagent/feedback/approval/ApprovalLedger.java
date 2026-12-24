package com.example.dataagent.feedback.approval;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * 规则补丁审批账本：幂等登记、先审后效与撤销追溯。
 *
 * <p>为什么由账本统一控制生效集合：让「未经批准的规则永不进入生成与门禁」
 * 成为结构性约束，而不是靠每个调用点自觉判断。
 */
public class ApprovalLedger {

    private static final String EVENT_SUBMITTED = "PENDING";
    private static final String EVENT_APPROVED_PREFIX = "APPROVED:";
    private static final String EVENT_REJECTED_PREFIX = "REJECTED:";
    private static final String EVENT_REVOKED_PREFIX = "REVOKED:";

    private final Map<String, PatchApprovalRecord> byKey = new LinkedHashMap<>();

    /**
     * 幂等提交一条待审补丁；已存在则原样返回，绝不降级已批准补丁。
     *
     * @param tenant 租户
     * @param outcomeId 失败用例标识
     * @param category 失败类别
     * @param description 补充内容
     * @return 既有或新建的审批记录
     */
    public PatchApprovalRecord submit(String tenant, String outcomeId, String category, String description) {
        PatchIdempotencyKey key = new PatchIdempotencyKey(tenant, outcomeId, category);
        PatchApprovalRecord existing = byKey.get(key.asText());
        if (existing != null) {
            return existing;
        }
        PatchApprovalRecord record = new PatchApprovalRecord(
                key, description, PatchStatus.PENDING, "", "", List.of(EVENT_SUBMITTED));
        byKey.put(key.asText(), record);
        return record;
    }

    /**
     * 批准一条待审补丁。
     *
     * @param key 幂等键
     * @param reviewer 审批人；不可为空
     * @return 更新后的记录
     * @throws IllegalArgumentException 补丁不存在或审批人为空
     * @throws IllegalStateException 非待审状态不可批准
     */
    public PatchApprovalRecord approve(PatchIdempotencyKey key, String reviewer) {
        if (reviewer == null || reviewer.isBlank()) {
            throw new IllegalArgumentException("审批人不能为空");
        }
        PatchApprovalRecord record = require(key);
        if (record.status() != PatchStatus.PENDING) {
            throw new IllegalStateException("只有待审补丁可以批准，当前状态：" + record.status());
        }
        PatchApprovalRecord updated = new PatchApprovalRecord(
                key, record.description(), PatchStatus.APPROVED, reviewer.trim(), "",
                append(record.history(), EVENT_APPROVED_PREFIX + reviewer.trim()));
        byKey.put(key.asText(), updated);
        return updated;
    }

    /**
     * 拒绝一条待审补丁，拒绝后不进入生效集合且保留追溯。
     *
     * @param key 幂等键
     * @param reason 拒绝原因；不可为空
     * @return 更新后的记录
     * @throws IllegalArgumentException 补丁不存在或原因为空
     * @throws IllegalStateException 非待审状态不可拒绝
     */
    public PatchApprovalRecord reject(PatchIdempotencyKey key, String reason) {
        if (reason == null || reason.isBlank()) {
            throw new IllegalArgumentException("拒绝原因不能为空");
        }
        PatchApprovalRecord record = require(key);
        if (record.status() != PatchStatus.PENDING) {
            throw new IllegalStateException("只有待审补丁可以拒绝，当前状态：" + record.status());
        }
        PatchApprovalRecord updated = new PatchApprovalRecord(
                key, record.description(), PatchStatus.REJECTED, record.reviewer(), reason.trim(),
                append(record.history(), EVENT_REJECTED_PREFIX + reason.trim()));
        byKey.put(key.asText(), updated);
        return updated;
    }

    /**
     * 撤销一条已批准补丁。
     *
     * @param key 幂等键
     * @param reason 撤销原因；不可为空
     * @return 更新后的记录
     * @throws IllegalStateException 非已批准状态不可撤销
     */
    public PatchApprovalRecord revoke(PatchIdempotencyKey key, String reason) {
        if (reason == null || reason.isBlank()) {
            throw new IllegalArgumentException("撤销原因不能为空");
        }
        PatchApprovalRecord record = require(key);
        if (record.status() != PatchStatus.APPROVED) {
            throw new IllegalStateException("只有已批准补丁可以撤销，当前状态：" + record.status());
        }
        PatchApprovalRecord updated = new PatchApprovalRecord(
                key, record.description(), PatchStatus.REVOKED, record.reviewer(), reason.trim(),
                append(record.history(), EVENT_REVOKED_PREFIX + reason.trim()));
        byKey.put(key.asText(), updated);
        return updated;
    }

    /** 查询单条记录。 */
    public Optional<PatchApprovalRecord> record(PatchIdempotencyKey key) {
        return Optional.ofNullable(byKey.get(key.asText()));
    }

    /** 全部记录，按提交顺序。 */
    public List<PatchApprovalRecord> records() {
        return List.copyOf(byKey.values());
    }

    /** 已生效补丁内容集合：只有 APPROVED 状态才出现。 */
    public List<String> effectiveDescriptions() {
        List<String> descriptions = new ArrayList<>();
        for (PatchApprovalRecord record : byKey.values()) {
            if (record.effective()) {
                descriptions.add(record.description());
            }
        }
        return descriptions;
    }

    private PatchApprovalRecord require(PatchIdempotencyKey key) {
        PatchApprovalRecord record = byKey.get(key.asText());
        if (record == null) {
            throw new IllegalArgumentException("补丁不存在：" + key.asText());
        }
        return record;
    }

    private static List<String> append(List<String> history, String event) {
        List<String> next = new ArrayList<>(history);
        next.add(event);
        return next;
    }
}
