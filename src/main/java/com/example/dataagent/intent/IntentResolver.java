package com.example.dataagent.intent;

import com.example.dataagent.generate.QueryIntent;
import com.example.dataagent.semantic.SemanticRegistry;

/**
 * 把提问解析成查询意图。
 *
 * <p>为什么是接口：模型解析与显式参数是两个可替换的策略，
 * 上层不该关心用的是哪一个。
 */
public interface IntentResolver {

    /**
     * 在指定租户的本体内解析意图。
     *
     * <p>为什么必须带租户：提示里要列出可用指标与列，而这些是租户私有的；
     * 不带租户就只能看到默认租户，等于把隔离留在入口。
     *
     * @param tenant 请求所属租户
     * @param question 原始提问
     * @param explicit 调用方显式给出的意图；可空
     * @return 解析结果，带来源标记
     */
    ResolvedIntent resolve(String tenant, String question, QueryIntent explicit);

    /**
     * 使用默认租户解析，仅供演示、评测与旧调用。
     *
     * @param question 原始提问
     * @param explicit 调用方显式给出的意图；可空
     * @return 解析结果
     */
    default ResolvedIntent resolve(String question, QueryIntent explicit) {
        return resolve(SemanticRegistry.DEFAULT_TENANT, question, explicit);
    }
}
