package com.example.dataagent.generate;

import com.example.dataagent.semantic.ContextPackage;
import com.example.dataagent.semantic.MetricDefinition;
import com.example.dataagent.semantic.SemanticRegistry;
import com.example.dataagent.verify.AssertionType;
import com.example.dataagent.verify.StructuredConclusion;
import java.math.BigDecimal;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 把「提问 → 上下文 → 意图 → SQL → 执行 → 草稿结论」串起来。
 *
 * <p>为什么拆成两步：门禁必须在执行之前跑，否则缺强制过滤的 SQL 已经真实执行过。
 * {@link #generateSql} 只产出 SQL，由调用方决定是否执行。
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
     * 只生成 SQL，不执行（默认租户）。
     *
     * @param question 原始提问
     * @param intent 查询意图
     * @param context 已装配的语义上下文
     * @return SQL
     */
    public String generateSql(String question, QueryIntent intent, ContextPackage context) {
        return generateSql(SemanticRegistry.DEFAULT_TENANT, question, intent, context);
    }

    /**
     * 只生成 SQL，不执行。
     *
     * @param tenant 请求所属租户
     * @param question 原始提问
     * @param intent 查询意图
     * @param context 已装配的语义上下文
     * @return SQL
     * @throws IllegalArgumentException 指标未知时
     */
    public String generateSql(String tenant, String question, QueryIntent intent, ContextPackage context) {
        MetricDefinition metric = resolveMetric(tenant, intent);
        return sqlGenerator.generate(intent, metric);
    }

    /**
     * 执行已经生成并（可选）通过门禁的 SQL，产出完整产物。
     *
     * @param question 原始提问
     * @param sql 已生成的 SQL
     * @param intent 查询意图
     * @param context 已装配的语义上下文
     * @return 产物；执行失败或空结果时草稿结论为 null
     */
    public AnalysisArtifact execute(String question, String sql, QueryIntent intent, ContextPackage context) {
        QueryResult result = executor.execute(sql);

        String conclusion = null;
        if (!result.failed() && !result.isEmpty()) {
            conclusion = "查询返回 " + result.rowCount() + " 行数据。";
        }
        List<String> tables = context.tables().isEmpty() ? List.of(intent.table()) : context.tables();
        return new AnalysisArtifact(question, sql, result, tables, conclusion);
    }

    /**
     * 把结果整理成可被机器核对的结论。
     *
     * <p>数值取自结果的第一列可解析数值，维度取自第一列文本。
     * 没有可解析数值时返回 null：没有数值的结论不可信。
     *
     * @param metricName 口径名
     * @param result 执行结果
     * @return 结构化结论；无法构造时为 null
     */
    public static StructuredConclusion conclude(String metricName, QueryResult result) {
        if (result == null || result.failed() || result.isEmpty()) {
            return null;
        }
        ResultRow first = result.rows().get(0);
        Map<String, BigDecimal> values = new LinkedHashMap<>();
        Map<String, String> dimensions = new LinkedHashMap<>();
        for (Map.Entry<String, Object> column : first.values().entrySet()) {
            Object raw = column.getValue();
            if (raw instanceof Number number) {
                values.put(column.getKey(), new BigDecimal(number.toString()));
            } else if (raw != null) {
                try {
                    values.put(column.getKey(), new BigDecimal(raw.toString()));
                } catch (NumberFormatException notNumeric) {
                    dimensions.putIfAbsent(column.getKey(), raw.toString());
                }
            }
        }
        if (values.isEmpty()) {
            return null;
        }
        String text = "查询返回 " + result.rowCount() + " 行数据。";
        return new StructuredConclusion(metricName, values, dimensions, AssertionType.EQUALS, text);
    }

    /**
     * 生成并执行，不带门禁。保留给评测与测试，在线服务必须分两步调用。
     *
     * @param question 原始提问
     * @param intent 查询意图
     * @param context 已装配的语义上下文
     * @return 产物
     */
    public AnalysisArtifact generate(String question, QueryIntent intent, ContextPackage context) {
        String sql = generateSql(question, intent, context);
        return execute(question, sql, intent, context);
    }

    private MetricDefinition resolveMetric(String tenant, QueryIntent intent) {
        if (intent.metric() == null) {
            return null;
        }
        // 未知指标必须报错：否则会退化成 select *，看起来有结果，其实口径全丢。
        return registry.metric(tenant, intent.metric()).orElseThrow(() -> new IllegalArgumentException(
                "未知指标：" + intent.metric()));
    }
}
