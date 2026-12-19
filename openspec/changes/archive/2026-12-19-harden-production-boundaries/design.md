# Design

## 1. 执行顺序：门禁前移到执行之前

现状（`web/AnalysisService.java:81-90`）：`generator.generate(...)` 内部完成 `executor.execute(sql)`，之后才 `gate.check(artifact, metric)`。强制过滤缺失的 SQL 已经真实跑过。

目标顺序：

```
意图解析 → 上下文装配 → SQL 生成
  → 执行前门禁（可解析 / 单语句 / 必须 SELECT / 强制过滤 / 期望列）
     失败 → 直接返回不可信响应，不执行
  → 执行（超时 + 行数上限 + 只读连接）
  → 执行后门禁（执行失败 / 空结果 / 截断）
  → 盲审 → 结构化比对 → 响应
```

关键设计点：`GeneratorAgent` 现在同时负责「生成 + 执行」，必须拆成 `SqlGenerator`（只产出 SQL）与执行两步，才能让门禁插在中间。这是本次最大的结构改动。

轨迹新增 `SQL_BLOCKED` 步骤，表达「在执行前被拦下」，避免把被拦下误记为执行失败。

## 2. QueryExecutor 的资源上限

```java
statement.setQueryTimeout(limits.queryTimeoutSeconds());
statement.setMaxRows(limits.maxRows());
```

`maxRows` 同时限制 JDBC 读入的行数，避免大结果集进内存。截断判定：读到的行数 == maxRows 且 `next()` 仍为真时标记 `truncated`。`QueryResult` 增加 `truncated` 字段。

配置来源环境变量：`QUERY_TIMEOUT_SECONDS`（默认 30）、`QUERY_MAX_ROWS`（默认 1000）。

## 3. 语句白名单

放在 `gate` 包，基于 JSqlParser 的 `Statement` 类型判断：

- `Select`（含 `PlainSelect` / `SetOperationList`）→ 合法
- `WithItem` 包裹但最终为 `Select` → 合法
- `Update` / `Insert` / `Delete` / `Merge` / `DDL` / `Block`（多语句）→ 非法，给出类型名

不复用正则。与既有 `AstFilters` 共用一次解析结果，避免重复解析。

## 4. 只读连接

`DataSources.pooled()` 改为 `config.setReadOnly(true)`，去掉 `kind != Kind.H2` 的例外。H2 只读连接执行写入会报错，已有测试需确认。

## 5. 按租户的本体

现在 `SemanticRegistry` 是单例、无租户。改为：

```java
public class SemanticRegistry {
    private final Map<String, TenantOntology> byTenant;  // 内部
    public Optional<MetricDefinition> metric(String tenant, String name);
    public List<String> columns(String tenant, String table);
}
```

不新建平行类，直接在现有注册表上扩展（架构约束 A1：先搜索再新建）。为保持测试与演示简单，保留 `default` 租户的便捷方法。

装载：

- `OntologyLoader`：从 YAML/JSON 读，复用 `registerMetric` / `registerRelationship` 的契约校验。
- `JdbcOntologyOverride`：从 `ontology_metric` 表读取覆盖。
- 优先级：数据库 > 文件 > 内置演示。

## 6. 意图解析

新增 `intent/IntentResolver` 接口，两个实现：

- `LlmIntentResolver`：提示只给提问 + 本体摘要（指标名、表、列），要求输出 JSON `{metric, table, dimension, filters}`。不包含任何 SQL。
- `ExplicitIntentResolver`：直接用请求参数。

`ValidatedIntentResolver` 装饰器负责校验：指标存在、表存在、维度在列里、过滤列存在。失败抛 `IllegalArgumentException`，由 `AnalysisService` 决定是否回退。

响应新增 `intentSource` 字段（`llm` / `explicit`）。

## 7. 请求 ID、审计、限流

- `RequestId`: 优先取 `X-Request-Id`（限制字符集与长度），否则 `UUID`。
- `AuditLog`: 每行一条 JSON，写到 `AUDIT_LOG_DIR/<yyyy-MM-dd>.jsonl`，用 `yyyy` 小写。字段见规格。令牌永不写入。
- `RateLimiter`: 令牌桶，`Map<String, Bucket>` 按租户，`ConcurrentHashMap`。配置 `RATE_LIMIT_PER_MINUTE`（默认 60）。返回 429 + `Retry-After`。

`AnalysisServer.handleAnalyze` 的顺序：请求 ID → 鉴权 → 限流 → 解析 → 服务 → 审计（finally）。

## 8. 结构化结论

```java
public record StructuredConclusion(
        String metricName,
        Map<String, BigDecimal> values,   // 数值必须 BigDecimal
        Map<String, String> dimensions,
        AssertionType assertion) { }
```

`AssertionType`: `DECREASE` / `INCREASE` / `TOP_SHARE` / `EQUALS` / `UNKNOWN`。

`ConclusionComparator` 改为比较两个 `StructuredConclusion`：

- 口径名不同 → PARTIAL
- 数值逐个 `abs(a-b) <= tolerance`（`BigDecimal`，默认 `0.0001`）→ 不等则 PARTIAL 并列出字段
- 维度不同 → PARTIAL
- 全等价 → PASSED

文本结论保留为 `displayText`，不参与比较。

## 9. L3 难度评测

沿用既有难度口径（L1 封闭取数、L2 半开放分析、L3 开放探索）。`EvalCase` 增加 `Difficulty` 的既有枚举复用（不新增平行枚举），`BaselineEvaluator` 报告按难度分组 `Map<Difficulty, Double>`。

L3 用例执行方式：启动 `AnalysisServer`（随机端口）→ 用 `HttpClient` 发真实请求 → 检查响应与轨迹。

失败回流：`FeedbackLoop.absorb` 增加产出待审用例（存到 `pending_case` 表），`FeedbackStore` 增加 `savePendingCase` / `approvePendingCase` / `loadApprovedCase`。

## 10. 兼容与迁移

- `AnalysisResponse` 只增字段（`intentSource`、`requestId`、`truncated`），不改已有字段名 → 前端向后兼容。
- `SemanticRegistry` 的旧单参方法保留，内部转 `default` 租户 → 旧测试可编译。
- `ConclusionComparator.compare(ReviewOpinion, String)` 旧签名保留并委托新实现，避免一次性改动过多测试；但基线评测与在线服务必须走新实现。

## 11. 测试策略

| 层 | 内容 |
|---|---|
| L1 | 白名单（每类语句）、超时与行数配置、结构化比对（容差/口径/维度）、租户隔离、限流桶、请求 ID、审计脱敏 |
| L2 | `AnalysisService` 顺序（缺过滤不执行）、`HttpApiTest`（401/429/请求头/400）、`FeedbackStore`（pending_case） |
| L3 | 真实 Postgres + 真实 HTTP：成功、缺强制过滤、空结果、不可信报告 |
| 前端 | Playwright：请求 ID 可见、429 提示、结构化结论渲染 |

## 12. 决策表

| 决策点 | 选项 | 选定 | 理由 | 不选其他选项的原因 |
|---|---|---|---|---|
| 门禁位置 | 执行前 / 执行后 / 两段 | 两段 | 语法与口径只需 SQL，数据完整性需要结果 | 只前移会让空结果判断失去依据；不拆则执行不可避免 |
| 行数上限实现 | JDBC maxRows / 应用层截断 | JDBC maxRows + 截断标记 | 数据库驱动层就停止读入 | 应用层截断已经 OOM |
| 超时实现 | JDBC queryTimeout / 线程 Future | queryTimeout | 数据库真正中止语句 | Future 取消不保证语句停止，连接仍被占用 |
| 租户本体 | 新建 TenantRegistry / 扩展 SemanticRegistry | 扩展 | 已有抽象，避免平行接口（A1） | 新建会出现两套校验逻辑 |
| 意图解析 | LLM / 显式 / LLM+校验+回退 | 第三种 | 兼顾体验与可控 | 纯 LLM 会编造列名；纯显式没有自然语言 |
| 结论比对 | 正则 / 结构化等价 | 结构化 | 正则对语义一无所知 | 正则会把不同口径的相同数字判为一致 |
| 限流位置 | 网关 / 应用内 | 应用内 | 单条慢 SQL 也要按主体限；演示环境无网关 | 只靠网关在本地与内网试点时等于没有 |
