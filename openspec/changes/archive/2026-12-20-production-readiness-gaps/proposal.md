# Proposal

## Why

上一轮 `harden-production-boundaries` 把六项能力的**类与单元测试**补齐了，但四个关键闭环没有接到生产路径上：
租户身份在入口鉴权后就被丢弃、在线盲审不产出结构化结论因而比较器实际在比对草稿自己、
文档宣称的运行配置在主入口根本没有被读取、以及非预期异常会绕过审计与请求 ID 直接变成 500。
这些不是「还可以更好」，而是让既有结论（多租户隔离、可信报告、可配置）不成立的原因。

## What Changes

**租户贯穿到语义层**

- `AnalysisService.analyze` 显式接收租户，并传给意图解析、上下文装配、指标解析三处的全部元数据读取。
- 租户为空时拒绝请求，**不回落到 `default`**；`default` 只留给演示与评测。
- 增加一条架构测试：在线包内不得调用 `SemanticRegistry` 的无租户重载。

**独立结构化复核**

- `LlmReviewer` 要求模型输出结构化 JSON，并解析为 `StructuredConclusion`。
- **BREAKING**：`AnalysisService` 不再用草稿字段补齐独立结论；复核缺字段时判 `PARTIAL` 并列出缺失项。
- `ConclusionComparator` 改为双向核对数值键。

**运行配置真的生效**

- 新增 `RuntimeConfiguration`：统一读取并校验 `QUERY_TIMEOUT_SECONDS`、`QUERY_MAX_ROWS`、
  `RATE_LIMIT_PER_MINUTE`、`AUDIT_LOG_DIR`、`DB_POOL_SIZE`，非法值拒绝启动。
- `AnalysisServer.main` 与 `Wiring` 改为从它取配置，删除写死的 60 次限流与 `target/audit` 审计目录。

**请求健壮性**

- `/api/analyze` 统一异常出口：任何未预期异常都返回 500，带请求 ID，并且**一定写审计**。
- 限制请求体大小，超限返回 413。
- `AnalysisServer.stop()` 改为优雅停机：先停止接收新请求，再给在途请求一段宽限时间，超时才强制中断。

## Capabilities

### New Capabilities

- `runtime-configuration`: 运行配置的唯一读取与校验入口，非法值拒绝启动，文档宣称的变量必须真的被读取。
- `service-resilience`: 请求的统一异常出口、请求体上限与优雅停机。

### Modified Capabilities

- `semantic-foundation`: 元数据读取必须带租户上下文，在线路径不得使用无租户重载。
- `intent-resolution`: 意图解析必须在该租户可见的本体内校验。
- `independent-verification`: 独立结论不得由草稿补齐，比较必须双向。
- `production-deployment`: 审计目录、限流额度与连接池必须来自配置而非写死。

## Impact

- 代码：`web/AnalysisService`、`web/AnalysisServer`、`web/Wiring`、`verify/LlmReviewer`、
  `verify/ConclusionComparator`、`intent/*`、`semantic/ContextAssembler`、`generate/QueryExecutor`、
  `store/DataSources`，以及新增的 `web/RuntimeConfiguration`。
- 接口：`POST /api/analyze` 的请求契约不变，响应新增可选字段；`AnalysisService.analyze` 签名变化（内部 API）。
- 配置：`AUDIT_LOG_DIR`、`RATE_LIMIT_PER_MINUTE`、`DB_POOL_SIZE` 从「文档里存在」变为「真的生效」。
- 测试：`AnalysisServiceTest`、`HttpApiTest`、`EndToEndTest`、`RealBackendE2ETest`、`ConclusionComparatorTest`、
  `ValidatedIntentResolverTest` 需要按新语义更新；新增架构测试与配置测试。
