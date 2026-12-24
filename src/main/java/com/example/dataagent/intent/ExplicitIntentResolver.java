package com.example.dataagent.intent;

import com.example.dataagent.generate.QueryIntent;

/**
 * 直接使用调用方给出的意图。
 *
 * <p>为什么保留：没有模型时系统必须仍可用，且它是模型失败时的回退目标。
 */
public class ExplicitIntentResolver implements IntentResolver {

    /**
     * 使用显式参数。
     *
     * @param tenant 租户（显式意图不查本体，故此处不影响结果）
     * @param question 原始提问
     * @param explicit 显式意图
     * @return 解析结果
     */
    @Override
    public ResolvedIntent resolve(String tenant, String question, QueryIntent explicit) {
        if (explicit == null) {
            throw new IllegalArgumentException("没有可用的显式意图");
        }
        return new ResolvedIntent(explicit, IntentSource.EXPLICIT);
    }
}
