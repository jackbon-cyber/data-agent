package com.example.dataagent.generate;

import com.example.dataagent.semantic.MetricDefinition;

/**
 * SQL 生成器。
 *
 * <p>之所以是接口：真实系统会用大模型，示例用确定性模板。
 * 门禁与复核不关心 SQL 是谁写的，因此可以独立替换与测试。
 */
public interface SqlGenerator {

    /**
     * 根据意图与口径生成 SQL。
     *
     * @param intent 查询意图
     * @param metric 指标口径；可空
     * @return SQL 文本
     */
    String generate(QueryIntent intent, MetricDefinition metric);
}
