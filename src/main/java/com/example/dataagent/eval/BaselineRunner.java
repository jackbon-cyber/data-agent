package com.example.dataagent.eval;

import com.example.dataagent.demo.DemoData;
import com.example.dataagent.demo.DemoOntology;
import com.example.dataagent.generate.GeneratorAgent;
import com.example.dataagent.generate.QueryExecutor;
import com.example.dataagent.generate.SqlGenerator;
import com.example.dataagent.generate.TemplateSqlGenerator;
import com.example.dataagent.llm.ChatClient;
import com.example.dataagent.llm.LlmConfig;
import com.example.dataagent.generate.LlmSqlGenerator;
import com.example.dataagent.feedback.FeedbackLoop;
import com.example.dataagent.semantic.SemanticRegistry;
import com.example.dataagent.store.FeedbackStore;
import java.nio.file.Path;

/**
 * 跑基线评测并写出报告。
 *
 * <p>用法：设置 LLM_BASE_URL / LLM_API_KEY 后用 {@code mvn exec} 或直接 java 运行。
 * 没设密钥时用离线实现，仍可产出可比对的基线。
 */
public final class BaselineRunner {

    private BaselineRunner() {
    }

    /**
     * 执行评测。
     *
     * @param args 可选：输出路径
     * @throws Exception 写入失败
     */
    public static void main(String[] args) throws Exception {
        SemanticRegistry registry = DemoOntology.build();
        QueryExecutor executor = new QueryExecutor(DemoData.create());

        String label = "offline";
        SqlGenerator generator = new TemplateSqlGenerator();
        try {
            LlmConfig config = LlmConfig.fromEnvironment();
            generator = new LlmSqlGenerator(new ChatClient(config));
            label = config.model();
        } catch (IllegalStateException noKey) {
            System.out.println("未配置模型，使用离线实现：" + noKey.getMessage());
        }

        BaselineEvaluator evaluator = new BaselineEvaluator(
                registry, new GeneratorAgent(registry, generator, executor));
        BaselineEvaluator.Report report = evaluator.run(BaselineCases.all(), label);

        Path out = Path.of(args.length > 0 ? args[0] : "target/eval/baseline.json");
        BaselineEvaluator.write(report, out);

        // 失败自动回流：错题入库，规则待审批。
        Path feedbackFile = Path.of(args.length > 1 ? args[1] : "target/eval/feedback");
        FeedbackLoop.Outcome absorbed = new FeedbackLoop(new FeedbackStore(feedbackFile)).absorb(report);

        System.out.printf("模型 %s：%d/%d 通过（%.0f%%）%n",
                report.model(), report.passed(), report.total(), report.passRate() * 100);
        report.outcomes().forEach(outcome -> {
            System.out.printf("  %s %s  %s%n",
                    outcome.passed() ? "PASS" : "FAIL", outcome.id(),
                    outcome.passed() ? "" : String.join(" | ", outcome.reasons()));
        });
        System.out.printf("回流：%d 条错题入库，%d 条规则补充待审批%n",
                absorbed.casesSaved(), absorbed.patches().size());
        System.out.println("报告已写入：" + out);
    }
}
