package com.example.dataagent.generate;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.example.dataagent.demo.DemoData;
import com.example.dataagent.semantic.ContextAssembler;
import com.example.dataagent.semantic.SemanticRegistry;
import java.util.List;
import org.junit.jupiter.api.Test;

class GeneratorAgentTest {

    private final SemanticRegistry registry = new SemanticRegistry();
    private final QueryExecutor executor = new QueryExecutor(DemoData.create());

    @Test
    void unknownMetricIsRejectedInsteadOfDegrading() {
        // 静默退化成 select * 会产出「有结果但口径全丢」的报告，比报错更糟。
        GeneratorAgent agent = new GeneratorAgent(registry, new TemplateSqlGenerator(), executor);
        IllegalArgumentException error = assertThrows(IllegalArgumentException.class, () -> agent.generate(
                "随便问", new QueryIntent("不存在的指标", "search_event", null, List.of()),
                new ContextAssembler(registry).assemble("随便问")));
        assertTrue(error.getMessage().contains("不存在的指标"));
    }

    @Test
    void failedExecutionProducesNoConclusion() {
        // 没有数据就没有结论：模型最容易在失败时照样写出合理的一段话。
        GeneratorAgent agent = new GeneratorAgent(registry, new TemplateSqlGenerator(), executor);
        AnalysisArtifact artifact = agent.generate(
                "查不存在的表", new QueryIntent(null, "missing_table", null, List.of()),
                new ContextAssembler(registry).assemble("查不存在的表"));
        assertTrue(artifact.result().failed());
        org.junit.jupiter.api.Assertions.assertNull(artifact.draftConclusion());
    }

    @Test
    void successfulExecutionProducesArtifact() {
        GeneratorAgent agent = new GeneratorAgent(registry, new TemplateSqlGenerator(), executor);
        AnalysisArtifact artifact = agent.generate(
                "查产线", new QueryIntent(null, "production_line", null, List.of()),
                new ContextAssembler(registry).assemble("查产线"));
        assertTrue(artifact.result().rowCount() > 0);
        org.junit.jupiter.api.Assertions.assertNotNull(artifact.draftConclusion());
    }
}
