package com.example.dataagent.contract;

import java.util.List;
import java.util.Objects;

/**
 * Semantic Layer 计算逻辑：把指标表达式与聚合/精度约束显式声明，不塞进 Ontology。
 *
 * <p>为什么独立：净收入扣除退款、客单价按订单数还是客户数聚合，都是口径问题，
 * 与业务对象定义混在一起会让本体承担不属于它的职责。
 *
 * @param name 计算逻辑名
 * @param formula 计算式
 * @param precision 小数精度，可空表示不强制
 * @param requiredFilters 计算依赖的强制过滤
 */
public record CalculationDefinition(
        String name, String formula, Integer precision, List<String> requiredFilters) {

    public CalculationDefinition {
        if (name == null || name.isBlank()) {
            throw new IllegalArgumentException("计算逻辑必须有名字");
        }
        if (formula == null || formula.isBlank()) {
            throw new IllegalArgumentException("计算逻辑 " + name + " 必须有公式");
        }
        if (precision != null && precision < 0) {
            throw new IllegalArgumentException("精度不能为负数");
        }
        requiredFilters = List.copyOf(requiredFilters == null ? List.of() : requiredFilters);
        Objects.requireNonNull(name);
    }
}
