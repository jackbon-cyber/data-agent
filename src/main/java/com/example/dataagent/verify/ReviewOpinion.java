package com.example.dataagent.verify;

import java.util.List;

/**
 * 盲审意见。
 *
 * @param verdict 三级判定
 * @param independentConclusion 复核者独立得出的结论，不含草稿内容
 * @param reasons 判定依据
 * @param nextAction 建议的下一步
 * @param structured 结构化结论；盲审若只给文本则为 null
 */
public record ReviewOpinion(
        Verdict verdict,
        String independentConclusion,
        List<String> reasons,
        String nextAction,
        StructuredConclusion structured) {

    /** 兼容只有文本的旧构造。 */
    public ReviewOpinion(Verdict verdict, String independentConclusion, List<String> reasons, String nextAction) {
        this(verdict, independentConclusion, reasons, nextAction, null);
    }

    public ReviewOpinion {
        reasons = List.copyOf(reasons == null ? List.of() : reasons);
    }
}
