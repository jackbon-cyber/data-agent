package com.example.dataagent.intent;

import com.example.dataagent.generate.QueryIntent;

/**
 * 把提问解析成查询意图。
 *
 * <p>为什么是接口：模型解析与显式参数是两个可替换的策略，
 * 上层不该关心用的是哪一个。
 */
public interface IntentResolver {

    /**
     * 解析意图。
     *
     * @param question 原始提问
     * @param explicit 调用方显式给出的意图；可空
     * @return 解析结果，带来源标记
     */
    ResolvedIntent resolve(String question, QueryIntent explicit);
}
