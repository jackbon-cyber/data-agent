# ADR 0008：用 W3C traceparent 做轻量追踪

## 背景

现在只有一个 `X-Request-Id`，它能串起单次请求的日志，但无法表达调用层级与耗时，
也无法与外部系统的追踪对接。项目（以及同工作区的 agentos-platform）都没有任何追踪实现。

## 决策

1. 接受并解析 W3C `traceparent`（`version-traceid-spanid-flags`）；请求未携带时自行生成。
2. 请求 ID 与 trace ID 打通：响应头同时返回 `X-Request-Id` 与 `traceparent`，
   审计日志记录 trace ID、span ID、父 span ID。
3. 内部关键阶段（意图解析、SQL 执行、门禁、复核）各自开子 span，记录名称、起止时间与耗时，
   随审计记录落盘。
4. 格式非法的 `traceparent` 一律忽略并重新生成，不得因请求头格式错误而拒绝请求。
5. 采样由 `TRACING_SAMPLE_RATE` 控制；采样关闭时仍传播 trace ID，只是不记录 span。

## 为什么不选其他方案

| 方案 | 不选的原因 |
|---|---|
| 引入 OpenTelemetry SDK | 重依赖、需要 collector，违背零重依赖与最小可运行的目标 |
| 不做追踪，只强化日志 | 无法表达阶段耗时与调用层级，排障仍靠猜 |
| 只用自己的请求 ID 格式 | 无法与外部网关/前端追踪串联 |

## 后果

- span 只落到审计日志，没有可视化；需要时可再接 OTel 导出器，接口已按标准格式对齐。
- 审计日志单条会变大，需与轮转策略一起评估。
