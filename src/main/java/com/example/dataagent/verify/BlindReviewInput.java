package com.example.dataagent.verify;

import com.example.dataagent.generate.QueryResult;
import com.example.dataagent.semantic.MetricDefinition;

/**
 * 盲审的全部输入：只有四样。
 *
 * <p>为什么用类型而不是提示词来隔离：如果结构体里能装下草稿结论，
 * 迟早有人把它塞进去。「传不过去」比「请不要看」可靠。
 *
 * @param question 原始提问
 * @param metric 口径定义
 * @param sql 待审 SQL
 * @param result 查询结果
 */
public record BlindReviewInput(
        String question,
        MetricDefinition metric,
        String sql,
        QueryResult result) {
}
