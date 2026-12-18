package com.example.dataagent.generate;

import java.util.List;

/**
 * 一次生成的完整产物。
 *
 * <p>为什么要四项齐全：只给报告不给 SQL 和数据，就无法复核，也无法在出错时定位。
 *
 * @param question 原始提问
 * @param sql 生成的 SQL
 * @param result 执行结果
 * @param tablesUsed 用到的表
 * @param draftConclusion 草稿结论；执行失败时必须为 null
 */
public record AnalysisArtifact(
        String question,
        String sql,
        QueryResult result,
        List<String> tablesUsed,
        String draftConclusion) {

    public AnalysisArtifact {
        tablesUsed = List.copyOf(tablesUsed == null ? List.of() : tablesUsed);
    }
}
