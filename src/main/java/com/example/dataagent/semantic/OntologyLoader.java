package com.example.dataagent.semantic;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * 从 JSON 文件装载本体。
 *
 * <p>为什么用 JSON 而不是 YAML：不引入新依赖，且 Jackson 已在项目里。
 * 为什么装载必须复用注册表的契约校验：否则文件来源就成了绕过校验的后门。
 */
public final class OntologyLoader {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    private OntologyLoader() {
    }

    /**
     * 装载一个租户的本体。
     *
     * @param registry 目标注册表
     * @param tenant 租户
     * @param file 本体文件
     */
    public static void load(SemanticRegistry registry, String tenant, Path file) {
        if (!Files.exists(file)) {
            throw new IllegalArgumentException("本体文件不存在：" + file);
        }
        JsonNode root;
        try {
            root = MAPPER.readTree(Files.readString(file));
        } catch (IOException e) {
            throw new UncheckedIOException("读取本体文件失败：" + file, e);
        }
        load(registry, tenant, root);
    }

    /**
     * 装载已经解析的本体。
     *
     * @param registry 目标注册表
     * @param tenant 租户
     * @param root 本体根节点
     */
    public static void load(SemanticRegistry registry, String tenant, JsonNode root) {
        for (JsonNode object : root.path("objects")) {
            String name = required(object, "name", "对象");
            registry.registerObject(tenant, name, object.path("description").asText(""));
            List<String> columns = new ArrayList<>();
            object.path("columns").forEach(column -> columns.add(column.asText()));
            if (!columns.isEmpty()) {
                registry.registerColumns(tenant, name, columns);
            }
        }
        for (JsonNode metric : root.path("metrics")) {
            List<String> filters = strings(metric.path("requiredFilters"));
            List<String> dimensions = strings(metric.path("dimensions"));
            registry.registerMetric(tenant, new MetricDefinition(
                    required(metric, "name", "指标"),
                    required(metric, "expression", "指标表达式"),
                    filters, dimensions));
        }
        for (JsonNode relationship : root.path("relationships")) {
            registry.registerRelationship(tenant, new Relationship(
                    required(relationship, "name", "关系"),
                    required(relationship, "from", "关系起点"),
                    required(relationship, "to", "关系终点"),
                    required(relationship, "joinKey", "关系关联键"),
                    relationship.path("grain").asText(""),
                    Cardinality.valueOf(required(relationship, "cardinality", "关系基数"))));
        }
    }

    private static List<String> strings(JsonNode array) {
        List<String> values = new ArrayList<>();
        array.forEach(node -> values.add(node.asText()));
        return values;
    }

    private static String required(JsonNode node, String field, String what) {
        String value = node.path(field).asText("");
        if (value.isBlank()) {
            throw new IllegalArgumentException(what + "缺少字段 " + field);
        }
        return value;
    }
}
