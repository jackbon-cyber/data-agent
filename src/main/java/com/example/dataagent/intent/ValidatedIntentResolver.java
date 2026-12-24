package com.example.dataagent.intent;

import com.example.dataagent.generate.QueryIntent;
import com.example.dataagent.semantic.SemanticRegistry;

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

    private final IntentValidator validator;
    private final IntentResolver delegate;

    public ValidatedIntentResolver(SemanticRegistry registry, IntentResolver delegate) {
        this(new IntentValidator(registry), delegate);
    }

    public ValidatedIntentResolver(IntentValidator validator, IntentResolver delegate) {
        this.validator = validator;
        this.delegate = delegate;
    }

    @Override
    public ResolvedIntent resolve(String tenant, String question, QueryIntent explicit) {
        ResolvedIntent resolved;
        try {
            resolved = delegate.resolve(tenant, question, explicit);
        } catch (RuntimeException failure) {
            return fallbackOrRethrow(tenant, explicit, failure);
        }

        try {
            validator.validate(tenant, resolved.intent());
            return resolved;
        } catch (IllegalArgumentException invalid) {
            return fallbackOrRethrow(tenant, explicit, invalid);
        }
    }

    private ResolvedIntent fallbackOrRethrow(String tenant, QueryIntent explicit, RuntimeException cause) {
        if (explicit == null) {
            // 没有显式参数时绝不猜测，把原因原样抛回去。
            throw cause instanceof IllegalArgumentException illegal
                    ? illegal
                    : new IllegalArgumentException("意图解析失败：" + cause.getMessage(), cause);
        }
        // 回退目标同样要过校验：否则「显式参数」就成了绕开本体的后门。
        validator.validate(tenant, explicit);
        return new ResolvedIntent(explicit, IntentSource.EXPLICIT);
    }
}
