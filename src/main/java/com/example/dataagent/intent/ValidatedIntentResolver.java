package com.example.dataagent.intent;

import com.example.dataagent.generate.QueryIntent;
import com.example.dataagent.semantic.SemanticRegistry;
import java.util.List;

/**
 * 校验模型解析出的意图，并在失败时回退到显式参数。
 *
 * <p>为什么是装饰器：校验与「用哪个策略解析」是两件事，
 * 组合起来才能让任何解析器都受到同一套约束。
 *
 * <p>为什么校验失败不算回退：模型编造了指标或列，说明它这轮不可信，
 * 应当回退而不是把编造的值修正后继续。
 */
public class ValidatedIntentResolver implements IntentResolver {

    private final SemanticRegistry registry;
    private final IntentResolver delegate;

    public ValidatedIntentResolver(SemanticRegistry registry, IntentResolver delegate) {
        this.registry = registry;
        this.delegate = delegate;
    }

    @Override
    public ResolvedIntent resolve(String question, QueryIntent explicit) {
        ResolvedIntent resolved;
        try {
            resolved = delegate.resolve(question, explicit);
        } catch (RuntimeException failure) {
            return fallbackOrRethrow(explicit, failure);
        }

        try {
            validate(resolved.intent());
            return resolved;
        } catch (IllegalArgumentException invalid) {
            return fallbackOrRethrow(explicit, invalid);
        }
    }

    private ResolvedIntent fallbackOrRethrow(QueryIntent explicit, RuntimeException cause) {
        if (explicit == null) {
            // 没有显式参数时绝不猜测，把原因原样抛回去。
            throw cause instanceof IllegalArgumentException illegal
                    ? illegal
                    : new IllegalArgumentException("意图解析失败：" + cause.getMessage(), cause);
        }
        return new ResolvedIntent(explicit, IntentSource.EXPLICIT);
    }

    /**
     * 逐项校验意图，失败时指出具体是哪一项。
     *
     * @param intent 意图
     */
    void validate(QueryIntent intent) {
        if (intent.metric() != null && registry.metric(intent.metric()).isEmpty()) {
            throw new IllegalArgumentException("未知指标：" + intent.metric());
        }
        if (intent.table() != null) {
            List<String> columns = registry.columns(intent.table());
            if (intent.dimension() != null && !intent.dimension().isBlank()
                    && !columns.contains(intent.dimension())) {
                throw new IllegalArgumentException("未知列：" + intent.dimension()
                        + "，表 " + intent.table() + " 的列有 " + columns);
            }
            for (String filter : intent.filters()) {
                String column = filter.split("\\s*[=<>!]")[0].trim();
                if (column.contains(".")) {
                    column = column.substring(column.lastIndexOf('.') + 1);
                }
                if (!columns.contains(column)) {
                    throw new IllegalArgumentException("过滤条件引用了未知列：" + column);
                }
            }
        }
    }
}
