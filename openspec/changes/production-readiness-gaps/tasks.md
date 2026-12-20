# Tasks

## 1. 租户贯穿到语义层（semantic-foundation）

- [x] 1.1 `AnalysisService.analyze` 增加租户参数（首位），旧五参重载保留并委托；`mvn test` 全绿证明行为未变
- [x] 1.2 意图解析、上下文装配、指标解析三处改用带租户重载；`TenantContextTest` 断言两个租户同名指标各自生效
- [x] 1.3 租户为空或空白时抛 `IllegalArgumentException("缺少租户上下文")`，测试断言不会回落到 `default`
- [x] 1.4 `AnalysisServer.handleAnalyze` 把鉴权得到的租户传进去；`HttpApiTest` 与 `RealBackendE2ETest` 改为把本体注册到请求实际使用的租户
- [x] 1.5 架构测试：扫描 `web`/`generate`/`intent`/`semantic` 包，禁止调用 `SemanticRegistry` 无租户重载；失败信息指出文件与行；守卫自身有「必须能抓到违规」的自检
- [x] 1.6 `Wiring` 装载本体文件与数据库覆盖（存在时），缺省仍用演示本体；`WiringOntologyTest` 断言文件指标可见

## 2. 独立结构化复核（independent-verification）

- [x] 2.1 `LlmReviewer` 提示改为要求结构化 JSON，并通过 `ConclusionParser` 解析为 `StructuredConclusion`；解析失败时 `structured` 为 null 且保留原文
- [x] 2.2 `AnalysisService` 删除用草稿补齐独立结论的分支，改为缺字段判 `PARTIAL` 并列出缺失项；`AnalysisServiceTest` 覆盖「复核只有文本」「复核缺数值」「真正一致」三种
- [x] 2.3 `ConclusionComparator` 改为双向核对数值键；`ConclusionComparatorTest` 新增「草稿多出键」用例
- [x] 2.4 `IndependentReviewer` 也产出结构化结论（口径名取自它自己的输入），`IndependentReviewerTest` 断言非 null

## 3. 运行配置生效（runtime-configuration）

- [x] 3.1 新增 `web/RuntimeConfiguration`，读取并校验 `QUERY_TIMEOUT_SECONDS`、`QUERY_MAX_ROWS`、`RATE_LIMIT_PER_MINUTE`、`AUDIT_LOG_DIR`、`DB_POOL_SIZE`、`MAX_REQUEST_BYTES`、`SHUTDOWN_GRACE_SECONDS`（外加 `ONTOLOGY_FILE`）；`RuntimeConfigurationTest` 覆盖默认值、覆盖值、零/负数/非数字被拒且消息含变量名
- [x] 3.2 `AnalysisServer.main` 改用 `RuntimeConfiguration` 构造 `AuditLog`、`RateLimiter`、`QueryExecutor`、数据源与停机宽限期，并注册停机钩子；`WiringOntologyTest` 断言改了配置后组件取到新值
- [x] 3.3 `DataSources.fromEnvironment(poolSize)` 的连接池上限来自配置；`DataSourcesTest` 断言上限等于配置值
- [x] 3.4 更新 `docs/deployment.md` 的配置表，并删掉「无速率限制、无审计日志」这类已过期的缺口描述

## 4. 请求健壮性（service-resilience）

- [x] 4.1 `handleAnalyze` 统一异常出口：未预期异常返回 500（含请求 ID、不含堆栈）且一定写审计；`AnalysisServerResilienceTest` 断言 500 + 审计存在 + 不泄露内部消息
- [x] 4.2 请求体读取加大小上限（声明长度与实际字节双重检查），超限返回 413 且不进入业务；测试断言超限时生成器未被调用
- [x] 4.3 `stop()` 改为优雅停机：先停止接收，再等待宽限期，最后强制关闭线程池；测试断言在途请求拿到 200、停止后端口可重新绑定、重复停止安全
- [x] 4.4 更新 `docs/manual.md` 的状态码表（新增 413、429、500）与故障排查表，以及 `docs/deployment.md` 的停机说明

## 5. 集成验证

- [x] 5.1 `mvn test` 全量通过：设 `TEST_PG_URL` 连真实 PostgreSQL 时 **224 个测试、0 跳过、0 失败**；已写回 `docs/verification-report.md`
- [x] 5.2 Playwright 前端联调在真实模型（`qwen3.6-plus`）下 **7/7 通过**；请求 ID 与意图来源的断言仍有效
- [x] 5.3 更新 `docs/handoff.md` 与 `README.md`：反映本轮变化与仍然存在的缺口（L3 执行器、分布式限流、健康检查、打包）

## 本轮发现的真实缺陷

- `Wiring` 改用真实数据源后没有再装载演示数据：服务能启动、单元测试全绿，
  但每个请求都因「表不存在」失败，前端图表为空。
  修复后新增 `WiringOntologyTest.wiredRuntimeCanActuallyAnswerAQuestion` 锁住它。

## Workflow follow-up

- 归档前运行 `verify-e2e`，确认后可归档该变更。
- 归档后运行 `openspec validate --all --strict`。
