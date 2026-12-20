package com.example.dataagent.arch;

import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

/**
 * 在线路径不得调用 {@code SemanticRegistry} 的无租户重载。
 *
 * <p>为什么需要这条守卫：注册表早就能按租户分区，但只要有一个调用点
 * 用了无租户重载，它就会静默读到 {@code default} 租户的元数据；
 * 而这种错误不会抛异常，只会让某个租户看到别人的口径。
 *
 * <p>为什么允许演示与评测：它们本来就跑在单租户的样例数据上。
 */
class TenantPropagationArchTest {

    /** 必须带上租户的包。 */
    private static final List<String> GUARDED_PACKAGES = List.of(
            "web", "generate", "intent", "semantic");

    /** 注册表调用：接收者必须以 Registry/registry 结尾，否则会把 intent.metric() 这类访问器误判为违规。 */
    private static final String REGISTRY_RECEIVER = "\\b[A-Za-z0-9_]*[Rr]egistry";
    private static final String REGISTRY_METHODS = "(metric|metricNames|objectNames|columns|relationship)";

    /** 带实参的调用：只看第一个实参是不是租户。 */
    private static final Pattern TENANTLESS_CALL = Pattern.compile(
            REGISTRY_RECEIVER + "\\s*\\.\\s*" + REGISTRY_METHODS + "\\s*\\(\\s*([^,()\\s]+)");

    /** 合法时的第一个实参。 */
    private static final Pattern LOOKS_TENANTED = Pattern.compile(
            "^(tenant|租户|[A-Za-z0-9_]*[Tt]enant[A-Za-z0-9_]*)$");

    /** 完全不传参：一定是在读默认租户。 */
    private static final Pattern NO_ARGUMENT_CALL = Pattern.compile(
            REGISTRY_RECEIVER + "\\s*\\.\\s*" + REGISTRY_METHODS + "\\s*\\(\\s*\\)");

    @Test
    void onlinePathsAlwaysPassTenantToRegistry() throws IOException {        Path sourceRoot = Path.of("src/main/java/com/example/dataagent");
        List<String> violations = new ArrayList<>();

        for (String packageName : GUARDED_PACKAGES) {
            Path directory = sourceRoot.resolve(packageName);
            if (!Files.isDirectory(directory)) {
                continue;
            }
            try (Stream<Path> files = Files.walk(directory)) {
                for (Path file : files.filter(p -> p.toString().endsWith(".java")).toList()) {
                    collectViolations(file, violations);
                }
            }
        }

        assertTrue(violations.isEmpty(),
                "在线路径调用了 SemanticRegistry 的无租户重载（会静默读到 default 租户）：\n"
                        + String.join("\n", violations));
    }

    /**
     * 守卫自身必须能抓到违规，否则它永远为真、毫无意义。
     *
     * <p>这里把同一套匹配逻辑作用在几条样例上验证。
     */
    @Test
    void guardActuallyDetectsViolations() {
        assertTrue(violates("MetricDefinition m = registry.metric(name).orElseThrow();"),
                "无租户重载必须被判为违规");
        assertTrue(violates("for (String n : registry.metricNames()) {"),
                "完全不带参数也必须被判为违规");
        assertTrue(!violates("registry.metric(tenant, name);"),
                "显式传租户不应被判为违规");
        assertTrue(!violates("registry.columns(requestTenant, table);"),
                "租户变量名带 Tenant 也应被接受");
        assertTrue(!violates("// registry.metric(name) 是旧的写法"),
                "注释不应被判为违规");
        assertTrue(!violates("if (intent.metric() != null && registry.metric(tenant, intent.metric()).isEmpty()) {"),
                "intent.metric() 是 record 访问器，不是注册表调用，不得误判");
    }

    private boolean violates(String line) {
        String trimmed = line.strip();
        if (trimmed.startsWith("*") || trimmed.startsWith("//") || !mentionsRegistry(line)) {
            return false;
        }
        if (NO_ARGUMENT_CALL.matcher(line).find()) {
            return true;
        }
        Matcher matcher = TENANTLESS_CALL.matcher(line);
        while (matcher.find()) {
            if (!LOOKS_TENANTED.matcher(matcher.group(2)).find()) {
                return true;
            }
        }
        return false;
    }
    private void collectViolations(Path file, List<String> violations) throws IOException {
        List<String> lines = Files.readAllLines(file);
        for (int i = 0; i < lines.size(); i++) {
            String line = lines.get(i);
            String trimmed = line.strip();
            // 注释与兼容层自身不算。
            if (trimmed.startsWith("*") || trimmed.startsWith("//")) {
                continue;
            }
            if (!mentionsRegistry(line)) {
                continue;
            }
            if (NO_ARGUMENT_CALL.matcher(line).find()) {
                violations.add(file + ":" + (i + 1) + " -> " + trimmed);
                continue;
            }
            Matcher matcher = TENANTLESS_CALL.matcher(line);
            while (matcher.find()) {
                String arguments = matcher.group(2);
                if (LOOKS_TENANTED.matcher(arguments).find()) {
                    continue;
                }
                violations.add(file + ":" + (i + 1) + " -> " + trimmed);
            }
        }
    }

    /** 只看真正作用在注册表上的调用，避免误伤同名方法（例如 Map.of("columns", ...)）。 */
    private boolean mentionsRegistry(String line) {
        return line.contains("registry.") || line.contains("Registry.")
                || line.contains("registry\n") || line.contains("semanticRegistry.");
    }
}
