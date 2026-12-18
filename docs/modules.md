# 模块说明

按包划分。依赖方向只能向内：`web → eval/load → feedback/store → verify → gate → generate → semantic → llm`。

## semantic · 语义底座

| 类 | 职责 |
|---|---|
| `SemanticRegistry` | 注册对象、关系、指标；拒绝不完整定义 |
| `MetricDefinition` | 指标口径：表达式、强制过滤、可用维度 |
| `Relationship` | 表间关系：必须声明粒度（grain）与基数（cardinality）与连接键 |
| `OntologyObject` / `Cardinality` | 对象与基数枚举 |
| `ContextAssembler` / `ContextPackage` | 按提问只注入相关对象，并记录装配来源 |

约束：关系缺粒度或基数、指标缺表达式或强制过滤，一律拒绝注册。

## generate · 生成与执行

| 类 | 职责 |
|---|---|
| `GeneratorAgent` | 编排：意图 → SQL → 执行 → 草稿结论 |
| `SqlGenerator`（接口） | SQL 生成契约 |
| `TemplateSqlGenerator` | 确定性模板实现（离线可用） |
| `LlmSqlGenerator` | 由模型生成，输出先剥代码围栏再过门禁 |
| `QueryIntent` | 解析后的意图：指标、表、维度、过滤、列 |
| `QueryExecutor` / `QueryResult` / `ResultRow` | 在 JDBC 上执行并封装结果 |
| `AnalysisArtifact` | 产物：SQL、结果、轨迹、草稿结论；执行失败时不产出结论 |

## gate · 确定性门禁

| 类 | 职责 |
|---|---|
| `SqlGate` | 四类检查：语法执行、结果完整性、口径合规、产物齐全 |
| `AstFilters` | 用 JSqlParser 从语法树收集谓词（含子查询、CTE、JOIN ON） |
| `GateResult` / `GateIssue` | 通过与否，失败时携带具体原因 |

约束：不调用任何模型；基于语法树而非字符串匹配；失败即拒绝。

## verify · 独立复核

| 类 | 职责 |
|---|---|
| `BlindReviewInput` | **只有**提问、口径、SQL、结果四字段 |
| `BlindReviewer`（接口） | 复核契约 |
| `IndependentReviewer` | 独立重跑并比对结果 |
| `LlmReviewer` | 由模型复核，输入仍是四字段 |
| `ConclusionComparator` | 比较复核意见与草稿结论 |
| `Verdict` | 三级：PASSED / PARTIAL / FAILED，不提供布尔转换 |
| `ReviewOpinion` | 判定、差异说明、建议下一步 |

隔离在**类型层面**实现：草稿结论根本不在输入对象里。

## feedback · 评测与回流

| 类 | 职责 |
|---|---|
| `CaseRecord` | 一条错题：问题、SQL、判定、原因、指标 |
| `EvaluationSet` | 多次执行，区分「至少一轮通过」与「两轮均通过」 |
| `RulePatch` | 待审批的规则补充，批准前不生效 |
| `FeedbackLoop` | 把评测报告转成错题与规则补充 |

## eval · 基线评测

| 类 | 职责 |
|---|---|
| `BaselineCases` | 14 条标准用例（含 L2 难度与轨迹要求） |
| `BaselineEvaluator` | 跑用例并产出报告（结果 + 门禁 + 轨迹） |
| `BaselineComparison` | 与基线比较：IMPROVED / UNCHANGED / REGRESSED / INCOMPARABLE |
| `BaselineRunner` | 命令行入口，回退时以退出码 1 阻断 |
| `EvalCase` / `Difficulty` | 用例与难度（L1 取数 / L2 分析 / L3 探索） |

## trajectory · 执行轨迹

| 类 | 职责 |
|---|---|
| `Trajectory` | 步骤集合与缺失检测 |
| `TrajectoryRecorder` | 记录步骤 |

步骤：解析意图、装配上下文、生成 SQL、执行、门禁、强制过滤核对、独立复核、结论比对。

执行失败时**不会**记录「已执行」。

## store · 持久化

| 类 | 职责 |
|---|---|
| `DataSources` | HikariCP 连接池，支持 H2 / PostgreSQL / MySQL |
| `FeedbackStore` | 错题与规则的读写，**按租户隔离** |

## web · HTTP 与前端

| 类 | 职责 |
|---|---|
| `AnalysisServer` | **主启动类**（含 `main`）；路由、静态资源、TLS |
| `AnalysisService` | 串起生成 → 门禁 → 复核，并记录轨迹 |
| `AnalysisResponse` | 对外响应：SQL、结果、门禁、判定、`trusted`、轨迹 |
| `TenantAuth` | 令牌 → 租户映射，恒定时间比较 |
| `HttpsConfig` | 从环境变量装载 PKCS12 证书 |
| `Wiring` | 按环境变量装配运行时 |

前端：`src/main/resources/static/`（`index.html`、`app.css`、`app.js`），无外部依赖。

## llm · 模型接入

| 类 | 职责 |
|---|---|
| `ChatClient` | 基于 JDK HttpClient 的 OpenAI 兼容调用 |
| `LlmConfig` | 从环境变量读取地址、密钥、模型 |
| `LlmException` | 模型调用失败的显式异常 |

## load · 压测

`LoadTest`：并发 32 / 128 下的延迟与吞吐测量。
