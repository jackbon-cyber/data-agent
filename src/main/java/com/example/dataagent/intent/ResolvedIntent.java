package com.example.dataagent.intent;

import com.example.dataagent.generate.QueryIntent;

/**
 * 一次意图解析的结果。
 *
 * @param intent 意图
 * @param source 来源：模型解析还是显式参数
 */
public record ResolvedIntent(QueryIntent intent, IntentSource source) {
}
