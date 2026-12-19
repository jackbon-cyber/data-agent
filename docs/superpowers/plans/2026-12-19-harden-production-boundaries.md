# 施工单：harden-production-boundaries

对应 OpenSpec 变更：`openspec/changes/harden-production-boundaries/`（tasks 1–7）
本文件只写文件级步骤、函数签名与具体测试，不重复需求陈述。

约定：所有路径相对于 `data-agent/`。每一步先写失败测试，再写最小实现。

---

## 0. 前置

- 建 worktree：`git worktree add ../data-agent-harden -b harden-production-boundaries`
- 每个任务完成后跑一次 `mvn -q test`，不通过不进下一任务。
- 现有测试的迁移顺序：先让编译通过（保留旧签名并委托），再逐个改为新语义断言。

---

## 1. 只读 SQL 硬边界

### 1.1 新增 `src/main/java/com/example/dataagent/generate/QueryLimits.java`

```java
public record QueryLimits(int queryTimeoutSeconds, int maxRows) {
    public static final int DEFAULT_TIMEOUT_SECONDS = 30;
    public static final int DEFAULT_MAX_ROWS = 1000;

    public QueryLimits {
        if (queryTimeoutSeconds <= 0) throw new IllegalArgumentException("查询超时必须为正数");
        if (maxRows <= 0) throw new IllegalArgumentException("最大行数必须为正数");
    }

    public static QueryLimits fromEnvironment() { ... }          // QUERY_TIMEOUT_SECONDS / QUERY_MAX_ROWS
    public static QueryLimits of(int timeoutSeconds, int maxRows) { ... }
}
```

测试 `src/test/java/.../generate/QueryLimitsTest.java`：

- `defaultsAreSane`：无环境变量时取默认值
- `rejectsNonPositiveTimeout`：0 与 -1 抛异常
- `parsesEnvironmentOverride`：设置环境后读到新值（用可注入的 `Map<String,String>` 重载，避免依赖真实环境）

> 实现提示：`fromEnvironment()` 委托 `from(Map<String,String> env)`，测试才可注入。

### 1.2 修改 `QueryResult` 与 `QueryExecutor`

`QueryResult` 增加字段 `boolean truncated`，保留四参构造（委托 `truncated=false`）以兼容旧测试。

`QueryExecutor`：

```java
public QueryExecutor(DataSource dataSource) { this(dataSource, QueryLimits.of(30, 1000)); }
public QueryExecutor(DataSource dataSource, QueryLimits limits) { ... }
```

`execute(String sql)` 内：

```java
statement.setQueryTimeout(limits.queryTimeoutSeconds());
statement.setMaxRows(limits.maxRows() + 1);        // 多读一行用于判断是否截断
...
boolean truncated = rows.size() > limits.maxRows();
if (truncated) rows = rows.subList(0, limits.maxRows());
```

测试 `QueryExecutorTest`：

- `marksTruncationWhenOverLimit`：插入 5 行，上限 3 → 返回 3 行且 `truncated=true`
- `noTruncationAtExactLimit`：插入 3 行，上限 3 → 3 行且 `truncated=false`
- `timeoutIsReportedAsFailure`：上限按时长设置极短超时并执行慢查询 → `failed()==true` 且错误信息含超时

### 1.3 新增 `src/main/java/com/example/dataagent/gate/StatementWhitelist.java`

```java
public record WhitelistResult(boolean allowed, String reason, Statement statement) {
    public static WhitelistResult check(String sql) { ... }
}
```

判定：解析失败 → 不允许，原因「无法解析」；`Select` → 允许；`Statements`/`Block`（多语句）→ 不允许，「只允许单条语句」；其他 → 不允许，「只允许 SELECT，实际是 <类型名>」。

测试 `StatementWhitelistTest`（参数化）：

- `select 1` / `with t as (select 1) select * from t` / `select * from a union select * from b` → 允许
- `update t set x=1` / `delete from t` / `insert into t values (1)` / `drop table t` / `create table t (x int)` → 不允许
- `select 1; drop table t` → 不允许
- `selec from where` → 不允许

### 1.4 修改 `DataSources.pooled`

```java
config.setReadOnly(true);   // 原为 kind != Kind.H2
```

测试 `DataSourcesTest` 增加：`h2ConnectionIsReadOnly`（H2 内存库取连接，`connection.isReadOnly()` 为真）。

### 1.5 修改 `SqlGate`

```java
public GateResult checkBeforeExecution(String sql, MetricDefinition metric) { ... }
public GateResult checkAfterExecution(QueryResult result) { ... }
public GateResult check(AnalysisArtifact artifact, MetricDefinition metric) { ... } // 保留：组合两段
```

`GateIssue` 增加：`NON_QUERY_STATEMENT`、`MULTIPLE_STATEMENTS`、`ROW_LIMIT_EXCEEDED`。

测试 `SqlGateTest` 新增：

- `updateIsRejectedBeforeExecution`
- `missingFilterIsRejectedBeforeExecution`
- `truncatedResultIsRejectedAfterExecution`
- `emptyResultIsRejectedAfterExecution`
- 既有用例保持（`check` 仍可组合两段）

### 1.6 修改 `GeneratorAgent` 与 `AnalysisService`

`GeneratorAgent` 拆为：

```java
public String generateSql(String question, QueryIntent intent, ContextPackage context)
public AnalysisArtifact execute(String question, String sql, QueryIntent intent, ContextPackage context) // 不含门禁
```

> 更简单且低风险的方案：`GeneratorAgent` 只保留 `generateSql`，执行由 `AnalysisService` 调 `executor.execute`。采用此方案，`GeneratorAgentTest` 改为只断言 SQL。

`AnalysisService.analyze` 新顺序：

```java
String sql = generator.generateSql(question, intent, context);
GateResult before = gate.checkBeforeExecution(sql, metric.orElse(null));
if (!before.passed()) { recorder.mark(Trajectory.Step.SQL_BLOCKED); return AnalysisResponse.blocked(...); }
QueryResult result = executor.execute(sql);
GateResult after = gate.checkAfterExecution(result);
...
```

`Trajectory.Step` 增加 `SQL_BLOCKED`。

测试 `AnalysisServiceTest` 新增：

- `missingFilterNeverExecutesSql`：用 `CountingDataSource` 包装，断言执行次数为 0
- `blockedResponseIsNotTrusted`
- `truncatedResultIsNotTrusted`

---

## 2. 本体按租户

### 2.1 `SemanticRegistry` 扩展

```java
public void registerMetric(String tenant, MetricDefinition metric)
public Optional<MetricDefinition> metric(String tenant, String name)
public List<String> columns(String tenant, String table)
public void registerObject(String tenant, String name, String description)
public void registerColumns(String tenant, String object, List<String> columns)
public void registerRelationship(String tenant, Relationship relationship)
public Set<String> metricNames(String tenant)
// 旧签名保留，委托到 DEFAULT_TENANT
public static final String DEFAULT_TENANT = "default";
```

内部结构：`Map<String, TenantOntology>`，`TenantOntology` 为私有静态内部类持有原有的 4 个 Map。

测试 `SemanticRegistryTest` 新增：`tenantsAreIsolated`、`unknownObjectHasNoColumns`、`contractValidationStillAppliesPerTenant`。

### 2.2 `OntologyLoader`

```java
public final class OntologyLoader {
    public static void load(SemanticRegistry registry, String tenant, Path file) { ... }
}
```

JSON 结构（用 Jackson，若 YAML 需要额外依赖则用 JSON，避免新增依赖）：

```json
{ "objects": [{"name":"search_event","description":"...","columns":["id","category"]}],
  "metrics": [{"name":"有效点击率","expression":"...","requiredFilters":["..."],"dimensions":["category"]}],
  "relationships": [{"name":"...","from":"...","to":"...","joinKey":"...","grain":"...","cardinality":"ONE_TO_MANY"}] }
```

测试 `OntologyLoaderTest`：`loadsFromFile`、`rejectsRelationshipWithoutGrain`（断言异常信息含关系名与「粒度」）。

### 2.3 `JdbcOntologyOverride`

表：`ontology_metric(tenant, name, expression, required_filters, dimensions, updated_at)`。
方法：`apply(SemanticRegistry registry)`，读全部行并按租户注册（覆盖文件）。
优先级由装配顺序决定：演示 → 文件 → 数据库。

测试：`databaseOverridesFile`、`invalidRowIsRejectedAndOldValueKept`。

---

## 3. 意图解析

新增包 `src/main/java/com/example/dataagent/intent/`：

```java
public interface IntentResolver {
    ResolvedIntent resolve(String question, QueryIntent explicit);
}
public record ResolvedIntent(QueryIntent intent, IntentSource source) { }
public enum IntentSource { LLM, EXPLICIT }

public class ExplicitIntentResolver implements IntentResolver { }
public class LlmIntentResolver implements IntentResolver { }          // 依赖 ChatClient
public class ValidatedIntentResolver implements IntentResolver { }   // 装饰器
```

`LlmIntentResolver` 的提示只含：提问、指标名列表、表与列摘要。要求输出 JSON。解析失败抛 `IllegalArgumentException("意图格式不正确")`。

`ValidatedIntentResolver`：逐项校验，校验失败抛出带具体项的异常，并回退到 explicit（由 `AnalysisService` 决定）。

`AnalysisResponse` 增加字段 `String intentSource`。

测试 `intent/ValidatedIntentResolverTest`：`fabricatedMetricRejected`、`fabricatedColumnRejected`、`fallsBackToExplicitOnLlmFailure`、`noExplicitAndLlmFailsThrows`。

---

## 4. 请求 ID / 审计 / 限流

### 4.1 `web/RequestId.java`

```java
public static String fromOrCreate(String headerValue)   // 合法：长度 8..64，字符 [A-Za-z0-9-_]
```

### 4.2 `web/AuditLog.java`

```java
public AuditLog(Path directory)
public void record(AuditEntry entry)    // 追加到 <yyyy-MM-dd>.jsonl，yyyy 小写
public record AuditEntry(Instant time, String requestId, String tenant, String metric,
                         String sql, boolean gatePassed, String verdict, boolean trusted,
                         long elapsedMillis, int statusCode, String reason) { }
```

脱敏测试：传入含令牌的 reason 时，落盘内容不含令牌原文（对 `Bearer xxx` 做替换）。

### 4.3 `web/RateLimiter.java`

```java
public RateLimiter(int permitsPerMinute)
public Optional<Long> acquire(String key)   // 允许返回 empty；拒绝返回建议重试毫秒数
```

令牌桶：`Map<String, Bucket>`（`ConcurrentHashMap`），`Bucket` 用 `synchronized` 保护。

### 4.4 `AnalysisServer` 接入

`handleAnalyze` 顺序：

```java
String requestId = RequestId.fromOrCreate(exchange.getRequestHeaders().getFirst("X-Request-Id"));
exchange.getResponseHeaders().set("X-Request-Id", requestId);
identity = auth.authenticate(...);  if empty -> 401（不扣额度）
Optional<Long> retry = rateLimiter.acquire(identity.get().tenant());
if (retry.isPresent()) -> 429 + Retry-After
try { ... } finally { auditLog.record(...) }
```

构造函数增加 `AuditLog` 与 `RateLimiter`（保留旧构造并给出默认实现，避免一次改所有测试）。

测试 `HttpApiTest` 新增：`unauthorizedDoesNotConsumeQuota`、`rateLimitedReturns429`、`requestIdIsEchoed`、`requestIdIsGenerated`、`auditLogContainsNoToken`。

---

## 5. 结构化结论

新增 `verify/StructuredConclusion.java`、`verify/AssertionType.java`。

```java
public record StructuredConclusion(String metricName,
                                   Map<String, BigDecimal> values,
                                   Map<String, String> dimensions,
                                   AssertionType assertion,
                                   String displayText) { }
```

`ConclusionComparator`：

```java
public static final BigDecimal DEFAULT_TOLERANCE = new BigDecimal("0.0001");
public ReviewOpinion compare(StructuredConclusion draft, StructuredConclusion independent) { ... }
public ReviewOpinion compare(StructuredConclusion draft, StructuredConclusion independent, BigDecimal tolerance) { ... }
// 旧签名保留
public ReviewOpinion compare(ReviewOpinion opinion, String draftConclusion) { ... }
```

测试 `ConclusionComparatorTest` 改为结构化用例，保留旧用例标 `@Deprecated` 或删除（按 tasks 决定）。

---

## 6. L3 评测与回流

- `EvalCase` 增加 `EvalLayer layer`（`L1`/`L2`/`L3`）。
- `BaselineEvaluator.Report` 增加 `Map<EvalLayer, Double> passRateByLayer`。
- `trajectoryOf` 增加 `BLIND_REVIEWED` 与 `CONCLUSION_COMPARED`。
- `FeedbackStore` 新增：

```java
public void savePendingCase(String tenant, PendingCase pending)
public List<PendingCase> loadPendingCases(String tenant)
public boolean approvePendingCase(String tenant, long id)
```

表 `pending_case(id, tenant, question, metric, table, dimension, expected_verdict, approved, created_at)`。

- `FeedbackLoop.absorb` 对每条失败同时 `saveCase` 与 `savePendingCase`。
- L3 执行器 `eval/L3Runner`：启动 `AnalysisServer`（端口 0）→ `HttpClient` 发请求 → 断言。

测试：`EvaluationSetTest` 增补分层；`FeedbackStoreTest` 增补待审用例；`L3RunnerTest`（`@EnabledIfEnvironmentVariable` 依赖真实 Postgres）。

---

## 7. 端到端与文档

- `mvn test` 全量
- `RealBackendE2ETest`（Postgres 容器 `ontology-pg:55432`）
- `ui-tests/tests/workbench.spec.js` 增加：请求 ID 元素可见、结构化结论渲染、429 提示（用可配置的极小限额启动服务）
- 文档：`docs/modules.md`、`docs/deployment.md`（新环境变量）、`docs/manual.md`（新响应字段）、`docs/verification-report.md`、`docs/e2e-verification.md`、`README.md`
