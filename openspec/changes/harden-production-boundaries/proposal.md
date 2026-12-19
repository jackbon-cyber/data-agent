# Proposal

## Why

当前 data-agent 的可信架构（本体契约、纯代码门禁、盲审隔离、轨迹评测）已经成立，但运行边界仍是原型级：SQL 先执行后判定、无查询超时与行数上限、H2 数据源不设只读、本体硬编码、意图来自 API 参数、无审计与限流、结论比对是正则启发式、评测缺 L3 层与线上回流。这些问题里有一组会直接造成线上事故（慢 SQL 打满连接池、大结果集 OOM），另一组决定它能否接入真实业务。本次变更把它们一次性补齐到「可承载生产流量」的标准。

## What Changes

**只读 SQL 硬边界**

- 新增语句白名单：语法树级别只允许单条 SELECT（含 `WITH ... SELECT`），拒绝 DDL/DML/多语句。
- `QueryExecutor` 支持 `setQueryTimeout` 与 `setMaxRows`，值来自配置而非硬编码。
- 所有数据源（含 H2）都设连接只读；只读账号由部署配置负责。
- 门禁拆为执行前（可解析、单语句、必须 SELECT、强制过滤）与执行后（执行失败、空结果、行数超限）两段，强制过滤检查前移到执行之前。
- **BREAKING**：`AnalysisService` 在门禁失败时不再执行 SQL，响应语义随之改变。

**真实本体接入与按租户元数据隔离**

- 本体可从 YAML/JSON 文件加载，按租户分目录；同时支持数据库作为可选覆盖源。
- `SemanticRegistry` 增加按租户查询的能力，元数据读取必须带租户。

**意图解析 Agent 化**

- 新增意图解析器：由 LLM 从自然语言提问解析出 `QueryIntent`，解析结果必须过本体校验（指标、表、维度、列都存在），解析失败或缺信息时回退到显式参数。

**审计日志、请求 ID、限流**

- 每个请求分配请求 ID，写入响应头与审计日志。
- 审计日志记录：租户、请求 ID、指标、SQL、判定、耗时、结果码，按天落盘。
- 按租户/令牌的令牌桶限流，超限返回 429。

**结构化结论与语义等价比对**

- 结论改为结构化对象：数值、口径、维度、断言类型。
- 比对按字段做语义等价（含数值容差），文本只作为展示层。

**L3 评测集与线上失败回流**

- 新增 L3 评测层：真实数据库 + 真实 HTTP + 完整轨迹。
- 评测与线上失败自动回流成待审用例或待审批规则，沿用现有 `FeedbackLoop` 的审批约束。

## Capabilities

### New Capabilities

- `query-safety`: 只读 SQL 硬边界：语句白名单、查询超时、最大行数、连接只读，以及执行前/执行后门禁的分段。
- `ontology-loading`: 本体的真实接入（文件与数据库）、按租户隔离、运行时校验。
- `intent-resolution`: 从自然语言解析查询意图，并强制过本体校验，失败可回退。
- `request-observability`: 请求 ID、审计日志、限流。
- `structured-verification`: 结构化结论与语义等价比对。
- `evaluation-l3`: L3 端到端评测层与失败回流机制。

### Modified Capabilities

- `generate-and-gate`: 门禁从单段变为执行前/执行后两段，强制过滤检查前移，新增行数超限与语句白名单两类失败。
- `semantic-foundation`: 本体不再只有内存注册，支持文件/数据库加载与租户隔离。
- `independent-verification`: 复核比对从文本启发式改为结构化语义等价。
- `production-deployment`: 新增审计日志、请求 ID、限流与只读连接的部署要求。
- `evaluation-feedback`: 评测分层扩展到 L3，失败回流新增「待审用例」产物。
- `llm-integration`: 新增意图解析这一次模型调用，并明确其失败回退契约。

## Impact

- 代码：`web/AnalysisService`、`web/AnalysisServer`、`web/Wiring`、`web/AnalysisResponse`、`generate/QueryExecutor`、`generate/GeneratorAgent`、`generate/QueryIntent`、`gate/SqlGate`、`gate/GateIssue`、`semantic/SemanticRegistry`、`verify/ConclusionComparator`、`verify/ReviewOpinion`、`store/DataSources`、`eval/BaselineEvaluator`、`feedback/FeedbackLoop`，以及新增的意图解析、审计、限流、结构化结论类。
- 配置：新增环境变量（查询超时、最大行数、限流参数、本体目录）。
- 依赖：不新增第三方运行依赖，审计与限流用 JDK 实现。
- 测试：`SqlGateTest`、`AnalysisServiceTest`、`HttpApiTest`、`GeneratorAgentTest`、`ConclusionComparatorTest`、`IndependentReviewerTest`、`BaselineComparisonTest` 需要按新语义更新；新增 L3 端到端用例与前端 Playwright 用例。
- 文档：`GLOSSARY.md`、`docs/adr/0002-*`、`docs/modules.md`、`docs/deployment.md`、`docs/manual.md`、`docs/verification-report.md`、`docs/e2e-verification.md`。
