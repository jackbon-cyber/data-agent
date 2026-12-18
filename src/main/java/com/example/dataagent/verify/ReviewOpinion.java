package com.example.dataagent.verify;

import java.util.List;

/**
 * 盲审意见。
 *
 * @param verdict 三级判定
 * @param independentConclusion 复核者独立得出的结论，不含草稿内容
 * @param reasons 判定依据
 * @param nextAction 建议的下一步
 */
public record ReviewOpinion(
        Verdict verdict,
        String independentConclusion,
        List<String> reasons,
        String nextAction) {

    public ReviewOpinion {
        reasons = List.copyOf(reasons == null ? List.of() : reasons);
    }
}
