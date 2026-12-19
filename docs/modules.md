# 模块说明

按包划分。依赖方向只能向内：`web → eval/load → feedback/store → verify → gate → generate → semantic → llm`。

## semantic · 语义底座

| 类 | 职责 |
|---|---|
| `SemanticRegistry` | 注册对象、关系、指标；拒绝不完整定义；**按租户分区**，旧单参方法落到 `default` 租户 |
| `MetricDefinition` | 指标口径：表达式、强制过滤、可用维度 |
| `Relationship` | 表间关系：必须声明粒度（grain）与基数（cardinality）与连接键 |
| `OntologyObject` / `Cardinality` | 对象与基数枚举 |
| `ContextAssembler` / `ContextPackage` | 按提问只注入相关对象，并记录装配来源 |
| `OntologyLoader` | 从 JSON 文件装载本体，复用同一套契约校验 |

约束：关系缺粒度或基数、指标缺表达式或强制过滤，一律拒绝注册；元数据读取必须带租户。

## generate · 生成与执行

| 类 | 职责 |
|---|---|
| `GeneratorAgent` | 编排：意图 → SQL → 执行 → 草稿结论 |
| `SqlGenerator`（接口） | SQL 生成契约 |
| `TemplateSqlGenerator` | 确定性模板实现（离线可用） |
| `LlmSqlGenerator` | 由模型生成，输出先剥代码围栏再过门禁 |
| `QueryIntent` | 解析后的意图：指标、表、维度、过滤、列 |
| `QueryExecutor` / `QueryResult` / `ResultRow` | 在 JDBC 上执行并封装结果；施加查询超时与最大行数，并标记截断 |
| `QueryLimits` | 超时与行数上限，来自环境变量，非法值拒绝启动 |
| `AnalysisArtifact` | 产物：SQL、结果、轨迹、草稿结论；执行失败时不产出结论 |

## gate · 确定性门禁

| 类 | 职责 |
|---|---|
| `SqlGate` | 分两段：执行前（可解析、单语句、必须 SELECT、强制过滤）与执行后（失败、空结果、行数超限）；`check` 组合两段 |
| `StatementWhitelist` | 基于语法树只允许单条 SELECT（含 CTE），拒绝 DDL/DML/多语句 |
| `AstFilters` | 用 JSqlParser 从语法树收集谓词（含子查询、CTE、JOIN ON） |
| `GateResult` / `GateIssue` | 通过与否，失败时携带具体原因 |

约束：不调用任何模型；基于语法树而非字符串匹配；执行前失败则绝不执行。

## verify · 独立复核

| 类 | 职责 |
|---|---|
| `BlindReviewInput` | **只有**提问、口径、SQL、结果四字段 |
| `BlindReviewer`（接口） | 复核契约 |
| `IndependentReviewer` | 独立重跑并比对结果 |
| `LlmReviewer` | 由模型复核，输入仍是四字段 |
| `StructuredConclusion` | 结构化结论：口径名、带名字的数值（BigDecimal）、维度、断言类型、展示文本 |
| `AssertionType` | 断言类型：下降 / 上升 / 占比最高 / 等于 / 未知 |
| `ConclusionComparator` | 逐字段比较两份结构化结论（数值带可配容差），而不是从文本抽数字 |
| `Verdict` | 三级：PASSED / PARTIAL / FAILED，不提供布尔转换 |
| `ReviewOpinion` | 判定、差异说明、建议下一步 |

隔离在**类型层面**实现：草稿结论根本不在输入对象里。

## feedback · 评测与回流

| 类 | 职责 |
|---|---|
| `CaseRecord` | 一条错题：问题、SQL、判定、原因、指标 |
| `EvaluationSet` | 多次执行，区分「至少一轮通过」与「两轮均通过」 |
| `RulePatch` | 待审批的规则补充，批准前不生效 |
| `FeedbackLoop` | 把评测报告转成错题、规则补充与待审用例 |
| `PendingCase`（`FeedbackStore` 内） | 回流产生的待审用例，批准前不计分 |

## eval · 基线评测

| 类 | 职责 |
|---|---|
| `BaselineCases` | 14 条标准用例（含 L2 难度与轨迹要求） |
| `BaselineEvaluator` | 跑用例并产出报告（结果 + 门禁 + 轨迹 + 盲审），并按难度分组给出通过率 |
| `BaselineComparison` | 与基线比较：IMPROVED / UNCHANGED / REGRESSED / INCOMPARABLE |
| `BaselineRunner` | 命令行入口，回退时以退出码 1 阻断 |
| `EvalCase` / `Difficulty` | 用例与难度（L1 取数 / L2 分析 / L3 探索） |

## trajectory · 执行轨迹

| 类 | 职责 |
|---|---|
| `Trajectory` | 步骤集合与缺失检测 |
| `TrajectoryRecorder` | 记录步骤 |

步骤：解析意图、装配上下文、生成 SQL、**执行前门禁（失败则标记被拦下）**、执行、执行后门禁、强制过滤核对、独立复核、结论比对。

执行失败时**不会**记录「已执行」；被门禁拦下时记为 `SQL_BLOCKED`，与执行失败区分开。

## store · 持久化

| 类 | 职责 |
|---|---|
| `DataSources` | HikariCP 连接池，支持 H2 / PostgreSQL / MySQL；连接一律请求为只读 |
| `FeedbackStore` | 错题、规则与待审用例的读写，**按租户隔离** |
| `JdbcOntologyOverride` | 数据库中的本体定义，优先级高于文件 |

## web · HTTP 与前端

| 类 | 职责 |
|---|---|
| `AnalysisServer` | **主启动类**（含 `main`）；路由、静态资源、TLS、请求 ID、审计与限流 |
| `AnalysisService` | 串起意图解析 → 生成 → 执行前门禁 → 执行 → 执行后门禁 → 复核 → 结构化比对 |
| `AnalysisResponse` | 对外响应：SQL、结果、门禁、判定、`trusted`、轨迹、`intentSource` |
| `TenantAuth` | 令牌 → 租户映射，恒定时间比较 |
| `RequestId` | 复用合法的 `X-Request-Id`，否则生成 |
| `AuditLog` | 每次请求一行 JSON，按天落盘，写入前脱敏 |
| `RateLimiter` | 按租户的固定窗口令牌桶，超限 429 + `Retry-After` |
| `HttpsConfig` | 从环境变量装载 PKCS12 证书 |
| `Wiring` | 按环境变量装配运行时 |

前端：`src/main/resources/static/`（`index.html`、`app.css`、`app.js`），无外部依赖。

## intent · 意图解析

| 类 | 职责 |
|---|---|
| `IntentResolver`（接口） | 从提问解析查询意图 |
| `ExplicitIntentResolver` | 直接使用调用方参数（离线与回退目标） |
| `LlmIntentResolver` | 由模型解析成 JSON，不产出 SQL |
| `ValidatedIntentResolver` | 装饰器：逐项过本体校验，失败回退显式参数 |
| `ResolvedIntent` / `IntentSource` | 结果与来源标记（`LLM` / `EXPLICIT`） |

## llm · 模型接入

| 类 | 职责 |
|---|---|
| `ChatClient` | 基于 JDK HttpClient 的 OpenAI 兼容调用 |
| `LlmConfig` | 从环境变量读取地址、密钥、模型 |
| `LlmException` | 模型调用失败的显式异常 |

## load · 压测

`LoadTest`：并发 32 / 128 下的延迟与吞吐测量。
