package com.example.dataagent.eval;

import java.util.List;

/**
 * 一条评测用例。
 *
 * @param id 编号
 * @param question 提问
 * @param metric 指标名，可为空
 * @param table 主表
 * @param dimension 维度，可为空
 * @param mustPassGate 是否必须通过门禁
 * @param mustContainSql 生成的 SQL 必须包含的片段（用于核对口径是否被带上）
 * @param note 说明
 */
public record EvalCase(
        String id,
        String question,
        String metric,
        String table,
        String dimension,
        boolean mustPassGate,
        List<String> mustContainSql,
        String note) {

    public EvalCase {
        mustContainSql = List.copyOf(mustContainSql == null ? List.of() : mustContainSql);
    }

    /** 便捷构造。 */
    public static EvalCase of(String id, String question, String metric, String table, String dimension,
                              boolean mustPassGate, List<String> mustContainSql, String note) {
        return new EvalCase(id, question, metric, table, dimension, mustPassGate, mustContainSql, note);
    }
}
