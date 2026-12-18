package com.example.dataagent.generate;

import com.example.dataagent.semantic.ContextPackage;
import com.example.dataagent.semantic.MetricDefinition;
import com.example.dataagent.semantic.SemanticRegistry;
import java.util.List;

/**
 * 把「提问 → 上下文 → 意图 → SQL → 执行 → 草稿结论」串起来。
 *
 * <p>为什么失败时不写结论：SQL 失败或查空时，模型最危险的行为是照样写出
 * 一段读起来合理的结论。这里从源头堵住：没有数据就没有结论。
 */
public class GeneratorAgent {

    private final SemanticRegistry registry;
    private final SqlGenerator sqlGenerator;
    private final QueryExecutor executor;

    public GeneratorAgent(SemanticRegistry registry, SqlGenerator sqlGenerator, QueryExecutor executor) {
        this.registry = registry;
        this.sqlGenerator = sqlGenerator;
        this.executor = executor;
    }

    /**
     * 执行一次生成。
     *
     * @param question 原始提问
     * @param intent 查询意图
     * @param context 已装配的语义上下文
     * @return 产物；执行失败或空结果时草稿结论为 null
     */
    public AnalysisArtifact generate(String question, QueryIntent intent, ContextPackage context) {
        MetricDefinition metric = null;
        if (intent.metric() != null) {
            // 未知指标必须报错：否则会退化成 select *，看起来有结果，其实口径全丢。
            metric = registry.metric(intent.metric()).orElseThrow(() -> new IllegalArgumentException(
                    "未知指标：" + intent.metric()));
        }
        String sql = sqlGenerator.generate(intent, metric);
        QueryResult result = executor.execute(sql);

        String conclusion = null;
        if (!result.failed() && !result.isEmpty()) {
            conclusion = "查询返回 " + result.rowCount() + " 行数据。";
        }
        List<String> tables = context.tables().isEmpty() ? List.of(intent.table()) : context.tables();
        return new AnalysisArtifact(question, sql, result, tables, conclusion);
    }
}
