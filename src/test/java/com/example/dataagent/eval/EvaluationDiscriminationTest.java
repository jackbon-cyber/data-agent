package com.example.dataagent.eval;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.example.dataagent.demo.DemoData;
import com.example.dataagent.demo.DemoOntology;
import com.example.dataagent.generate.AnalysisArtifact;
import com.example.dataagent.generate.GeneratorAgent;
import com.example.dataagent.generate.QueryExecutor;
import com.example.dataagent.generate.QueryIntent;
import com.example.dataagent.generate.SqlGenerator;
import com.example.dataagent.semantic.MetricDefinition;
import com.example.dataagent.semantic.SemanticRegistry;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * 证明评测集有区分度：喂给它一个已知有缺陷的生成器，通过率必须下降。
 *
 * <p>为什么要有这个测试：「12 条全过」既可能是模型好，也可能是题太简单。
 * 把同一个评测集套在一个故意漏掉强制过滤的生成器上，如果分数不降，
 * 说明这套用例根本测不出问题，那 12/12 就毫无意义。
 */
class EvaluationDiscriminationTest {

    /** 故意漏掉口径强制过滤的生成器：这是最典型也最危险的缺陷。 */
    private static final class ForgetfulGenerator implements SqlGenerator {
        @Override
        public String generate(QueryIntent intent, MetricDefinition metric) {
            StringBuilder sql = new StringBuilder("select ");
            sql.append(metric == null ? "*" : metric.expression());
            sql.append(" from ").append(intent.table());
            if (intent.dimension() != null && !intent.dimension().isBlank()) {
                sql.append(" group by ").append(intent.dimension());
            }
            // 关键缺陷：从不拼入 metric.requiredFilters()
            return sql.toString();
        }
    }

    /** 只拼维度、不拼指标的正确实现，用来对照。 */
    private static final class CorrectGenerator implements SqlGenerator {
        @Override
        public String generate(QueryIntent intent, MetricDefinition metric) {
            StringBuilder sql = new StringBuilder("select ");
            if (intent.dimension() != null && !intent.dimension().isBlank()) {
                sql.append(intent.dimension()).append(", ");
            }
            sql.append(metric == null ? "*" : metric.expression());
            sql.append(" from ").append(intent.table());
            if (metric != null && !metric.requiredFilters().isEmpty()) {
                sql.append(" where ").append(String.join(" and ", metric.requiredFilters()));
            }
            if (intent.dimension() != null && !intent.dimension().isBlank()) {
                sql.append(" group by ").append(intent.dimension());
            }
            return sql.toString();
        }
    }

    private BaselineEvaluator.Report runWith(SqlGenerator generator) {
        SemanticRegistry registry = DemoOntology.build();
        QueryExecutor executor = new QueryExecutor(DemoData.create());
        return new BaselineEvaluator(registry, new GeneratorAgent(registry, generator, executor))
                .run(BaselineCases.all(), "test");
    }

    @Test
    void correctGeneratorPassesAll() {
        BaselineEvaluator.Report report = runWith(new CorrectGenerator());
        assertEquals(report.total(), report.passed(),
                "正确实现应当全过：" + report.outcomes().stream()
                        .filter(o -> !o.passed()).map(o -> o.id() + o.reasons()).toList());
    }

    @Test
    void forgetfulGeneratorIsCaught() {
        // 若此处不降，说明评测集测不出「漏掉强制过滤」这种最危险的缺陷。
        BaselineEvaluator.Report report = runWith(new ForgetfulGenerator());
        assertTrue(report.passRate() < 1.0,
                "评测集没有区分度：漏掉强制过滤的生成器竟然全过");
    }

    @Test
    void discriminationIsReportedPerCase() {
        BaselineEvaluator.Report good = runWith(new CorrectGenerator());
        BaselineEvaluator.Report bad = runWith(new ForgetfulGenerator());
        BaselineComparison.Result result = BaselineComparison.compare(good, bad);
        assertEquals(BaselineComparison.Verdict.REGRESSED, result.verdict());
        assertTrue(result.blocks());
        assertTrue(result.newlyFailing().contains("C001"));
    }
}
