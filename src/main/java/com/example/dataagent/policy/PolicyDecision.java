package com.example.dataagent.policy;

import java.util.List;

/**
 * 共享数据访问策略的判定结果。
 *
 * <p>为什么必须带规则标识与具体原因：只给布尔值无法追溯是哪条护栏挡住了查询，
 * 也无法把违规原因写进执行轨迹。
 *
 * @param allowed 是否允许执行
 * @param violations 违规规则标识
 * @param reasons 每条违规的具体原因
 */
public record PolicyDecision(
        boolean allowed, List<PolicyViolation> violations, List<String> reasons) {

    public PolicyDecision {
        violations = List.copyOf(violations == null ? List.of() : violations);
        reasons = List.copyOf(reasons == null ? List.of() : reasons);
    }

    /** 通过。 */
    public static PolicyDecision pass() {
        return new PolicyDecision(true, List.of(), List.of());
    }

    /**
     * 拒绝并说明具体原因。
     *
     * @param violation 违规类别
     * @param reason 具体原因
     * @return 拒绝结论
     */
    public static PolicyDecision deny(PolicyViolation violation, String reason) {
        return new PolicyDecision(false, List.of(violation), List.of(reason));
    }
}
