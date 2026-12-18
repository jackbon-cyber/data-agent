package com.example.dataagent.gate;

import java.util.List;

/**
 * 门禁结论。
 *
 * @param passed 是否通过
 * @param issues 失败类别
 * @param reasons 每条失败的具体原因（人可读）
 */
public record GateResult(boolean passed, List<GateIssue> issues, List<String> reasons) {

    public GateResult {
        issues = List.copyOf(issues == null ? List.of() : issues);
        reasons = List.copyOf(reasons == null ? List.of() : reasons);
    }

    /**
     * 通过。
     *
     * @return 通过结论
     */
    public static GateResult pass() {
        return new GateResult(true, List.of(), List.of());
    }

    /**
     * 失败，并给出原因。
     *
     * @param issue 失败类别
     * @param reason 具体原因
     * @return 失败结论
     */
    public static GateResult fail(GateIssue issue, String reason) {
        return new GateResult(false, List.of(issue), List.of(reason));
    }
}
