package com.example.dataagent.intent;

import com.example.dataagent.generate.QueryIntent;

/**
 * 直接使用调用方给出的意图。
 *
 * <p>为什么保留：没有模型时系统必须仍可用，且它是模型失败时的回退目标。
 */
public class ExplicitIntentResolver implements IntentResolver {

    @Override
    public ResolvedIntent resolve(String question, QueryIntent explicit) {
        if (explicit == null) {
            throw new IllegalArgumentException("没有可用的显式意图");
        }
        return new ResolvedIntent(explicit, IntentSource.EXPLICIT);
    }
}
