package com.example.dataagent.semantic;

import java.util.List;

/**
 * 一次语义装配的结果：注入了什么，以及为什么。
 *
 * <p>为什么必须记录来源：上下文不可追溯时，出了问题无法回答「模型当时看到了什么」。
 *
 * @param metrics 注入的指标
 * @param tables 注入的表
 * @param notes 每个注入项的来源说明
 */
public record ContextPackage(
        List<MetricDefinition> metrics,
        List<String> tables,
        List<String> notes) {

    public ContextPackage {
        metrics = List.copyOf(metrics == null ? List.of() : metrics);
        tables = List.copyOf(tables == null ? List.of() : tables);
        notes = List.copyOf(notes == null ? List.of() : notes);
    }
}
