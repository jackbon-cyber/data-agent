package com.example.dataagent.semantic;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * 本体必须能从外部载体装载，且装载不能绕过契约校验。
 */
class OntologyLoaderTest {

    @TempDir
    Path tempDir;

    @Test
    void loadsObjectsAndMetricsFromFile() throws Exception {
        Path file = tempDir.resolve("ontology.json");
        Files.writeString(file, """
                {
                  "objects": [
                    {"name": "search_event", "description": "搜索事件", "columns": ["id", "category", "click_uv"]}
                  ],
                  "metrics": [
                    {"name": "有效点击率", "expression": "sum(click_uv) / sum(exposure_uv)",
                     "requiredFilters": ["is_test_account = 0"], "dimensions": ["category"]}
                  ]
                }
                """);
        SemanticRegistry registry = new SemanticRegistry();
        OntologyLoader.load(registry, "acme", file);

        assertEquals(1, registry.metricNames("acme").size());
        assertTrue(registry.metric("acme", "有效点击率").isPresent());
        assertEquals(3, registry.columns("acme", "search_event").size());
    }

    @Test
    void rejectsRelationshipWithoutGrain() throws Exception {
        Path file = tempDir.resolve("bad.json");
        Files.writeString(file, """
                {"relationships": [
                  {"name": "order_to_line", "from": "a", "to": "b", "joinKey": "id", "grain": "",
                   "cardinality": "MANY_TO_ONE"}
                ]}
                """);
        SemanticRegistry registry = new SemanticRegistry();
        IllegalArgumentException error = assertThrows(IllegalArgumentException.class,
                () -> OntologyLoader.load(registry, "acme", file));
        assertTrue(error.getMessage().contains("order_to_line"));
        assertTrue(error.getMessage().contains("粒度"));
    }

    @Test
    void rejectsMetricWithoutExpression() throws Exception {
        Path file = tempDir.resolve("no-expression.json");
        Files.writeString(file, """
                {"metrics": [{"name": "空表达式", "requiredFilters": []}]}
                """);
        SemanticRegistry registry = new SemanticRegistry();
        assertThrows(IllegalArgumentException.class, () -> OntologyLoader.load(registry, "acme", file));
    }

    @Test
    void missingFileIsAClearError() {
        SemanticRegistry registry = new SemanticRegistry();
        assertThrows(IllegalArgumentException.class,
                () -> OntologyLoader.load(registry, "acme", tempDir.resolve("nope.json")));
    }
}
