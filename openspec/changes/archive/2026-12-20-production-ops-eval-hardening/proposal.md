# Proposal

## Why

上一轮 `production-readiness-gaps` 把四个关键闭环接上了生产路径，但运维与评测层面仍有六处缺口，
它们中的每一条都会在生产里以「看起来正常、实际失效」的方式失败：

- 限流是单实例内存计数，横向扩容后实际额度按实例数翻倍，限流在最需要它的场景下失效。
- 没有健康检查端点，`/api/ontology` 被当作探活：它需要鉴权、依赖本体加载，
  本体损坏会被误判为进程死亡并被反复重启。
- 审计日志按天分文件但从不清理，磁盘迟早写满。
- 只有请求 ID，没有追踪上下文，无法表达调用层级与各阶段耗时。
- `Difficulty.L3` 只是一个枚举值，没有任何开放探索型用例与执行器，最难的评测口径形同虚设。
- 复核模型不按 JSON 输出时直接判为部分通过，把「格式抖动」与「真的只部分通过」混为一谈。

## What Changes

**共享限流**

- 抽出 `RateLimitStore` 接口，`RateLimiter` 只依赖接口。
- 默认 `InMemoryRateLimitStore`（单实例/测试），新增 `RedisRateLimitStore`（跨实例共享额度）。
- 存储不可用时放行并计数（fail-open），并在指标里暴露，绝不静默。
- 新增配置 `RATE_LIMIT_BACKEND`、`REDIS_URL`、`REDIS_TIMEOUT_MILLIS`。

**健康检查与指标**

- 新增 `/healthz`（存活，不依赖任何外部资源）、`/ready`（就绪，检查数据库与本体）、
  `/metrics`（Prometheus 文本格式）。
- `/api/ontology` 恢复为纯业务接口。
- 指标至少覆盖：请求数与耗时、状态码分布、门禁拦截、复核判定、限流拒绝、限流存储错误。

**审计轮转**

- 审计日志按天切分，并按 `AUDIT_LOG_RETENTION_DAYS` 清理旧文件；只删自己命名模式的文件。

**分布式追踪**

- 解析/生成 W3C `traceparent`，与 `X-Request-Id` 一起回写响应头。
- 关键阶段（意图解析、SQL 执行、门禁、复核）各开子 span，耗时随审计记录落盘。
- `TRACING_SAMPLE_RATE` 控制采样；非法请求头被忽略而非拒绝请求。

**L3 开放探索评测**

- 新增 `L3Case` + 轨迹断言（结构、内容、边界三类）与 `L3Evaluator`。
- 默认确定性桩模型（CI 可重复），`L3_REAL_MODEL=true` 时用真实模型并单独出报告。
- 报告给出 L3 通过率、平均步数与完整轨迹文件。

**复核格式自我修正**

- 复核输出不可解析时，带解析错误做**一次**重试；仍失败才判 `PARTIAL`，理由写明「不可解析」。
- 不放宽解析器去猜数值。

## Capabilities

### New Capabilities

- `operational-endpoints`: 存活、就绪与指标端点，以及它们不得泄露的东西。

### Modified Capabilities

- `request-observability`: 限流计数必须跨实例共享、审计必须轮转、追踪上下文必须传播。
- `runtime-configuration`: 新增共享限流、留存天数、采样率等变量的读取与校验。
- `independent-verification`: 复核格式失败必须先自我修正重试一次。
- `evaluation-l3`: L3 必须有真正的执行器与轨迹断言。

## Impact

- 代码：`web/RateLimiter`（改为依赖存储接口）、`web/AuditLog`（轮转）、`web/AnalysisServer`（新端点、
  追踪、spans）、`web/RuntimeConfiguration`（新变量）、`verify/LlmReviewer` 与 `verify/ConclusionParser`、
  `eval/*`（新增 L3 执行器与用例）；新增 `web/ratelimit/*`、`web/Metrics`、`web/TraceContext`。
- 接口：`POST /api/analyze` 请求契约不变；响应新增 `traceparent` 头。`/api/ontology` 行为恢复为业务接口。
- 配置：新增变量在未设置时都有默认值，向后兼容。
- 部署：探针需要从 `/api/ontology` 改为 `/healthz` 与 `/ready`。
