package com.example.dataagent.web;

import com.example.dataagent.demo.DemoData;
import com.example.dataagent.demo.DemoOntology;
import com.example.dataagent.generate.QueryExecutor;
import com.example.dataagent.generate.SqlGenerator;
import com.example.dataagent.generate.TemplateSqlGenerator;
import com.example.dataagent.llm.ChatClient;
import com.example.dataagent.llm.LlmConfig;
import com.example.dataagent.generate.LlmSqlGenerator;
import com.example.dataagent.semantic.SemanticRegistry;
import com.example.dataagent.verify.BlindReviewer;
import com.example.dataagent.verify.IndependentReviewer;
import com.example.dataagent.verify.LlmReviewer;
import javax.sql.DataSource;

/**
 * 装配：按环境变量决定用真实模型还是离线实现。
 *
 * <p>为什么保留离线实现：没有密钥时仍然能跑测试与演示，
 * 但真实模型一旦可用就优先使用，不需要改代码。
 */
public final class Wiring {

    private Wiring() {
    }

    /** 一次装配好的运行环境。 */
    public record Runtime(
            SemanticRegistry registry,
            QueryExecutor executor,
            SqlGenerator sqlGenerator,
            BlindReviewer reviewer,
            String modelLabel) {
    }

    /**
     * 按环境变量装配。
     *
     * @return 运行环境
     */
    public static Runtime create() {
        SemanticRegistry registry = DemoOntology.build();
        DataSource dataSource = DemoData.create();
        QueryExecutor executor = new QueryExecutor(dataSource);

        try {
            LlmConfig config = LlmConfig.fromEnvironment();
            ChatClient client = new ChatClient(config);
            return new Runtime(registry, executor,
                    new LlmSqlGenerator(client), new LlmReviewer(client, executor), config.model());
        } catch (IllegalStateException missingConfig) {
            // 没有密钥时退回离线实现，并在标签里说明，避免让人误以为调了模型。
            return new Runtime(registry, executor,
                    new TemplateSqlGenerator(), new IndependentReviewer(executor), "offline");
        }
    }
}
