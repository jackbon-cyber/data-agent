package com.example.dataagent.semantic;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * 按提问精准召回，而不是把所有文档塞进上下文。
 *
 * <p>为什么：全量塞入会让上下文变长，关键约束反而被忽略。
 */
public class ContextAssembler {

    private final SemanticRegistry registry;

    public ContextAssembler(SemanticRegistry registry) {
        this.registry = registry;
    }

    /**
     * 根据提问里出现的指标名与对象名装配上下文（默认租户）。
     *
     * <p>只给演示与评测使用：在线请求必须带上真实租户。
     *
     * @param question 自然语言提问
     * @return 上下文包
     */
    public ContextPackage assemble(String question) {
        return assemble(SemanticRegistry.DEFAULT_TENANT, question);
    }

    /**
     * 在指定租户的元数据里装配上下文。
     *
     * <p>为什么要租户：元数据若全局共享，一个租户就能看到另一个租户的口径与列名。
     *
     * @param tenant 租户
     * @param question 自然语言提问
     * @return 只含相关项的上下文包，并记录每项的来源
     */
    public ContextPackage assemble(String tenant, String question) {
        String text = question == null ? "" : question;
        List<MetricDefinition> metrics = new ArrayList<>();
        List<String> notes = new ArrayList<>();
        Set<String> tables = new LinkedHashSet<>();

        for (String metricName : registry.metricNames(tenant)) {
            if (text.contains(metricName)) {
                MetricDefinition metric = registry.metric(tenant, metricName)
                        .orElseThrow(() -> new IllegalStateException("指标在列举后消失：" + metricName));
                metrics.add(metric);
                notes.add("指标 " + metricName + "：提问中直接出现");
            }
        }

        for (String objectName : registry.objectNames(tenant)) {
            if (text.contains(objectName)) {
                tables.add(objectName);
                notes.add("表 " + objectName + "：提问中出现该对象名");
            }
        }

        return new ContextPackage(metrics, List.copyOf(tables), notes);
    }
}
