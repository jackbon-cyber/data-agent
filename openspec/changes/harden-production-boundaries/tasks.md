# Tasks

## 1. 只读 SQL 硬边界（query-safety）

- [ ] 1.1 `QueryLimits` 配置对象：`QUERY_TIMEOUT_SECONDS`（默认 30）、`QUERY_MAX_ROWS`（默认 1000），非法值（负数/零）拒绝启动
- [ ] 1.2 `QueryResult` 增加 `truncated` 字段，`QueryExecutor` 用 `setQueryTimeout` / `setMaxRows`，读到上限且仍有下一行时标记截断
- [ ] 1.3 `StatementWhitelist`：基于 JSqlParser 判断单语句且为 SELECT（含 CTE），非查询语句返回具体类型名
- [ ] 1.4 `DataSources.pooled()` 去掉 H2 例外，所有连接 `readOnly=true`
- [ ] 1.5 `SqlGate` 拆为 `checkBeforeExecution(sql, metric)` 与 `checkAfterExecution(result)`；`GateIssue` 增加 `NON_QUERY_STATEMENT`、`MULTIPLE_STATEMENTS`、`ROW_LIMIT_EXCEEDED`
- [ ] 1.6 `GeneratorAgent` 拆为「只生成 SQL」与「执行」两步；`AnalysisService` 按新顺序编排，轨迹新增 `SQL_BLOCKED`
- [ ] 1.7 测试：白名单每类语句、超时、行数截断、H2 只读、缺过滤不执行（用可计数的数据源证明零次执行）

## 2. 真实本体接入与租户隔离（ontology-loading）

- [ ] 2.1 `SemanticRegistry` 扩展为按租户读取，保留 `default` 租户的旧方法签名
- [ ] 2.2 `OntologyLoader`：YAML/JSON 装载，复用既有契约校验，错误指出具体条目
- [ ] 2.3 `JdbcOntologyOverride`：`ontology_metric` 表覆盖，优先级数据库 > 文件 > 演示
- [ ] 2.4 运行时更新入口：校验失败保留旧定义
- [ ] 2.5 测试：双租户共存、跨租户不可见、文件装载、覆盖优先级、非法定义拒绝

## 3. 意图解析 Agent 化（intent-resolution）

- [ ] 3.1 `IntentResolver` 接口 + `ExplicitIntentResolver` + `LlmIntentResolver`（输出 JSON，不含 SQL）
- [ ] 3.2 `ValidatedIntentResolver`：指标/表/维度/过滤列逐项过本体校验，失败指出具体项
- [ ] 3.3 `AnalysisService` 回退策略：模型失败或校验失败时用显式参数，响应新增 `intentSource`
- [ ] 3.4 测试：编造指标/列被拒、模型超时回退、无显式参数时明确失败、解析器不产出 SQL

## 4. 请求 ID、审计日志、限流（request-observability）

- [ ] 4.1 `RequestId` 工具：复用合法 `X-Request-Id`，否则生成；写入响应头
- [ ] 4.2 `AuditLog`：按天 JSONL 落盘，字段完整，令牌与密钥脱敏（测试断言日志中不含令牌片段）
- [ ] 4.3 `RateLimiter`：按租户令牌桶，`RATE_LIMIT_PER_MINUTE` 可配，超限 429 + `Retry-After`
- [ ] 4.4 `AnalysisServer` 接入：请求 ID → 鉴权 → 限流 → 业务 → 审计（finally）；未鉴权不消耗额度
- [ ] 4.5 测试：401 不扣额度、429、租户互不影响、请求 ID 串联、审计脱敏

## 5. 结构化结论与语义等比（structured-verification）

- [ ] 5.1 `StructuredConclusion`（数值用 `BigDecimal`）+ `AssertionType`
- [ ] 5.2 `GeneratorAgent` 与 `IndependentReviewer` 产出结构化结论
- [ ] 5.3 `ConclusionComparator` 改为字段级比较，容差常量可配；旧签名保留并委托
- [ ] 5.4 测试：容差内、超容差、口径不同、维度不同、相同数字不同口径不通过

## 6. L3 难度评测与失败回流（evaluation-l3）

- [ ] 6.1 `EvalCase` 复用既有 `Difficulty` 标注难度，`BaselineEvaluator` 报告按难度分组
- [ ] 6.2 基线轨迹重建包含盲审与结论比对步骤
- [ ] 6.3 L3（开放探索）用例：真实 HTTP 入口，覆盖成功、缺强制过滤、空结果、不可信报告
- [ ] 6.4 `FeedbackStore` 新增 `pending_case` 表与保存/审批/读取方法
- [ ] 6.5 `FeedbackLoop` 在失败时同时产出待审用例；未审批不计入通过率
- [ ] 6.6 测试：按难度分组报告、待审不计分、审批后计分、两轮稳定性

## 7. 端到端验证

- [ ] 7.1 `mvn test` 全量通过（含 H2 单元、Postgres 集成、HTTP 集成）
- [ ] 7.2 L3 真实场景：Docker Postgres 16 + 真实 HTTP + 真实模型端点
- [ ] 7.3 Playwright 前端联调：请求 ID 显示、结构化结论渲染、429 提示
- [ ] 7.4 文档同步：`docs/modules.md`、`docs/deployment.md`、`docs/manual.md`、`docs/verification-report.md`、`docs/e2e-verification.md`、`README`
