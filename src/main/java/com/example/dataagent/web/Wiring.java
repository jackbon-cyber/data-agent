package com.example.dataagent.web;

import com.example.dataagent.demo.DemoData;
import com.example.dataagent.demo.DemoOntology;
import com.example.dataagent.generate.QueryExecutor;
import com.example.dataagent.generate.SqlGenerator;
import com.example.dataagent.generate.TemplateSqlGenerator;
import com.example.dataagent.llm.ChatClient;
import com.example.dataagent.llm.LlmConfig;
import com.example.dataagent.generate.LlmSqlGenerator;
import com.example.dataagent.intent.ExplicitIntentResolver;
import com.example.dataagent.intent.IntentResolver;
import com.example.dataagent.intent.LlmIntentResolver;
import com.example.dataagent.intent.ValidatedIntentResolver;
import com.example.dataagent.semantic.OntologyLoader;
import com.example.dataagent.semantic.SemanticRegistry;
import com.example.dataagent.store.DataSources;
import com.example.dataagent.store.JdbcOntologyOverride;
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
            String modelLabel,
            ChatClient chatClient) {
        /** 有模型时用 LLM 解析意图并强制过本体验证，否则用显式参数。 */
        public IntentResolver intentResolver() {
            if (chatClient == null) {
                return new ExplicitIntentResolver();
            }
            return new ValidatedIntentResolver(registry, new LlmIntentResolver(registry, chatClient));
        }
    }

    /**
     * 按环境变量装配。
     *
     * @return 运行环境
     */
    public static Runtime create() {
        return create(RuntimeConfiguration.fromEnvironment());
    }

    /**
     * 按给定配置装配。
     *
     * <p>为什么配置从外面传进来：装配不该自己去读环境变量，
     * 否则测试就无法验证「改了变量之后组件真的取到新值」。
     *
     * @param configuration 运行配置
     * @return 运行环境
     */
    public static Runtime create(RuntimeConfiguration configuration) {
        DataSource dataSource = DataSources.fromEnvironment(configuration.databasePoolSize());
        // 只有退回内存库时才装载演示数据：绝不该往真实生产库里写演示表。
        if (isDefaultInMemoryDatabase()) {
            DemoData.load(dataSource);
        }
        SemanticRegistry registry = loadOntology(configuration);
        QueryExecutor executor = new QueryExecutor(dataSource, configuration.queryLimits());

        try {
            LlmConfig config = LlmConfig.fromEnvironment();
            ChatClient client = new ChatClient(config);
            return new Runtime(registry, executor,
                    new LlmSqlGenerator(client), new LlmReviewer(client, executor), config.model(), client);
        } catch (IllegalStateException missingConfig) {
            // 没有密钥时退回离线实现，并在标签里说明，避免让人误以为调了模型。
            return new Runtime(registry, executor,
                    new TemplateSqlGenerator(), new IndependentReviewer(executor), "offline", null);
        }
    }

    /**
     * 是否在用默认的内存库（也就是没有配置任何真实数据库）。
     *
     * @return 未配置 {@code DB_URL} 时为 true
     */
    private static boolean isDefaultInMemoryDatabase() {
        String url = System.getenv("DB_URL");
        return url == null || url.isBlank();
    }

    /**
     * 装载本体：内置演示 &lt; 文件 &lt; 数据库覆盖。
     *
     * <p>为什么必须真的装载文件与库：它们早就写好了，但从没被调用过，
     * 于是「支持外部本体」只存在于类的注释里。
     *
     * <p>为什么数据库覆盖用独立连接而不是只读池：覆盖表是写入口，
     * 而业务查询的池是只读的，混用会让只读保护名存实亡。
     *
     * @param configuration 运行配置
     * @param dataSource 业务数据源
     * @return 装载好的注册表
     */
    static SemanticRegistry loadOntology(RuntimeConfiguration configuration) {
        SemanticRegistry registry = new SemanticRegistry();
        // 演示本体是最低优先级的兜底：没有任何外部来源时仍然能跑。
        DemoOntology.register(registry, SemanticRegistry.DEFAULT_TENANT);

        if (configuration.ontologyFile() != null) {
            OntologyLoader.load(registry, SemanticRegistry.DEFAULT_TENANT, configuration.ontologyFile());
        }

        String jdbcUrl = System.getenv("DB_URL");
        if (jdbcUrl != null && !jdbcUrl.isBlank()) {
            JdbcOntologyOverride override = new JdbcOntologyOverride(jdbcUrl,
                    System.getenv().getOrDefault("DB_USER", ""),
                    System.getenv().getOrDefault("DB_PASSWORD", ""));
            override.init();
            override.apply(registry);
        }
        return registry;
    }
}
