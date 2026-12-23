package com.example.dataagent.feedback.approval;

import java.util.Objects;

/**
 * 规则补丁幂等键：由租户、失败用例标识与失败类别共同确定。
 *
 * <p>为什么包含类别：同一用例可能同时命中口径过滤与模板缺失两条不同规则，
 * 只用用例标识会把两类诊断合并丢失。
 *
 * @param tenant 租户
 * @param outcomeId 失败用例标识
 * @param category 失败类别（metric / gate / template）
 */
public record PatchIdempotencyKey(String tenant, String outcomeId, String category) {

    public PatchIdempotencyKey {
        if (tenant == null || tenant.isBlank()
                || outcomeId == null || outcomeId.isBlank()
                || category == null || category.isBlank()) {
            throw new IllegalArgumentException("补丁幂等键三段均不可为空");
        }
        tenant = tenant.trim();
        outcomeId = outcomeId.trim();
        category = category.trim();
        Objects.requireNonNull(tenant);
    }

    /** 归一化为可持久化的单一字符串键。 */
    public String asText() {
        return tenant + ":" + outcomeId + ":" + category;
    }
}
