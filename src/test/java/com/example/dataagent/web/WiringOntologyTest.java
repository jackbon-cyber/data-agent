package com.example.dataagent.web;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.example.dataagent.semantic.SemanticRegistry;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * 本体文件必须真的被装载，而不是「类存在、没人调用」。
 *
 * <p>为什么断言可见性：以前 {@code OntologyLoader} 有测试但启动路径从不调用它，
 * 于是配置了文件也没有任何效果。
 */
class WiringOntologyTest {

    @TempDir
    Path tempDir;

    private static final String ONTOLOGY_JSON = """
            {
              "objects": [
                {"name": "order_event", "description": "订单事件",
                 "columns": ["id", "channel", "paid_amount"]}
              ],
              "metrics": [
                {"name": "支付金额", "expression": "sum(paid_amount)",
                 "requiredFilters": [], "dimensions": ["channel"]}
              ]
            }
            """;

    @Test
    void ontologyFileIsLoadedOnTopOfDemoOntology() throws Exception {
        Path file = tempDir.resolve("ontology.json");
        Files.writeString(file, ONTOLOGY_JSON);

        SemanticRegistry registry = Wiring.loadOntology(
                RuntimeConfiguration.from(Map.of("ONTOLOGY_FILE", file.toString())));

        // 文件里的指标可见。
        assertTrue(registry.metric(SemanticRegistry.DEFAULT_TENANT, "支付金额").isPresent());
        assertTrue(registry.objectNames(SemanticRegistry.DEFAULT_TENANT).contains("order_event"));
        // 演示本体仍然在：文件只覆盖同名项，不该把兜底清空。
        assertTrue(registry.metric(SemanticRegistry.DEFAULT_TENANT, "有效点击率").isPresent());
    }

    @Test
    void withoutFileOnlyDemoOntologyIsUsed() {
        SemanticRegistry registry = Wiring.loadOntology(RuntimeConfiguration.defaults());
        assertTrue(registry.metric(SemanticRegistry.DEFAULT_TENANT, "有效点击率").isPresent());
        assertTrue(!registry.objectNames(SemanticRegistry.DEFAULT_TENANT).contains("order_event"));
    }

    @Test
    void missingOntologyFileFailsAtStartupNotOnFirstRequest() {
        // 配错了路径必须在启动时报错：否则第一个请求才会暴露，且原因被埋在 500 里。
        IllegalArgumentException error = org.junit.jupiter.api.Assertions.assertThrows(
                IllegalArgumentException.class,
                () -> Wiring.loadOntology(RuntimeConfiguration.from(
                        Map.of("ONTOLOGY_FILE", tempDir.resolve("nope.json").toString()))));
        assertTrue(error.getMessage().contains("nope.json"), error.getMessage());
    }

    @Test
    void queryLimitsComeFromConfiguration() throws Exception {
        Path file = tempDir.resolve("ontology.json");
        Files.writeString(file, ONTOLOGY_JSON);

        Wiring.Runtime runtime = Wiring.create(RuntimeConfiguration.from(Map.of(
                "QUERY_TIMEOUT_SECONDS", "7",
                "QUERY_MAX_ROWS", "42")));

        assertEquals(7, runtime.executor().limits().queryTimeoutSeconds());
        assertEquals(42, runtime.executor().limits().maxRows());
    }

    @Test
    void wiredRuntimeCanActuallyAnswerAQuestion() {
        // 只断言组件被构造出来是不够的：曾经因为少了演示数据装载，
        // 服务能启动、测试也全绿，但每个请求都因为「表不存在」而失败。
        Wiring.Runtime runtime = Wiring.create(RuntimeConfiguration.defaults());
        AnalysisService service =
                new AnalysisService(runtime.registry(), runtime.executor(), runtime.reviewer());
        service.useGenerator(runtime.sqlGenerator());
        service.useIntentResolver(runtime.intentResolver());

        AnalysisResponse response = service.analyze(
                "有效点击率为什么下降", "有效点击率", "search_event", "category", List.of());

        assertTrue(response.gatePassed(),
                "门禁应当通过，实际原因：" + response.gateReasons());
        assertTrue(!response.rows().isEmpty(),
                "应当真的查到数据，实际原因：" + response.gateReasons());
    }
}
