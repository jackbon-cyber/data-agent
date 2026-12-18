package com.example.dataagent.feedback;

import com.example.dataagent.verify.Verdict;
import java.util.List;

/**
 * 一条错题记录。
 *
 * <p>为什么记录失败类别而不是只记分数：分数告诉你变差了多少，
 * 类别才告诉你该改口径、改门禁还是改模板。
 *
 * @param question 原始提问
 * @param sql 当时的 SQL
 * @param verdict 当时的判定
 * @param reasons 失败原因
 * @param category 归因类别
 */
public record CaseRecord(
        String question,
        String sql,
        Verdict verdict,
        List<String> reasons,
        String category) {

    public CaseRecord {
        reasons = List.copyOf(reasons == null ? List.of() : reasons);
    }

    /**
     * 是否算错题：只有通过才不算。
     *
     * @return 是否错题
     */
    public boolean isFailure() {
        return verdict != Verdict.PASSED;
    }
}
