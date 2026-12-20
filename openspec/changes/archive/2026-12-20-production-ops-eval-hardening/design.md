# Design

## 总览

六项改动共享同一条主线：**把「看起来有」变成「真的生效，并且失效时看得见」**。
因此设计上统一遵循两条原则：

1. 每项能力都必须有一个**可观测的失败信号**（指标、审计字段或报告项），不允许静默降级。
2. 每项能力都必须能**在测试里被反证**：故意让它失效，测试必须失败。

## 1. 共享限流

```
AnalysisServer ──> RateLimiter ──> RateLimitStore (interface)
                                     ├── InMemoryRateLimitStore  (默认)
                                     └── RedisRateLimitStore     (跨实例)
```

- `RateLimitStore.hit(key, windowStartMillis, limit)` 返回 `Decision(allowed, remaining, retryAfterMillis)`。
- 固定窗口保留在存储实现内：窗口起点由 `now / windowMillis` 计算，所有实例得到同一个窗口键，
  这是跨实例一致的前提。原实现用「首次请求时间」作窗口起点，各实例起点不同，天然无法共享。
- Redis 实现：`INCR key` + 首次时 `PEXPIRE key windowMillis`，原子性依赖 Redis 单线程语义。
- fail-open：存储抛异常时返回放行，并 `Metrics.rateLimitStoreErrors++`。
- 配置：`RATE_LIMIT_BACKEND=memory|redis`（默认 memory）、`REDIS_URL`、`REDIS_TIMEOUT_MILLIS`。
  选了 redis 却没给 `REDIS_URL` → 启动失败。

**取舍**：不引入 Redis 客户端依赖，自研最小 RESP 客户端（只用到 `AUTH`、`INCR`、`PEXPIRE`、`PING`），
与项目「零重依赖」一致；代价是需要自己处理连接与超时，因此超时必须可配且有默认值。

## 2. 健康检查与指标

- `/healthz`：返回 `{"status":"alive"}`，不触碰任何依赖。
- `/ready`：逐项检查 `database`（`DataSource.getConnection().isValid(1)`）与 `ontology`（registry 非空），
  全通过 200，否则 503，body 为 `{"ready":false,"checks":{"database":"down","ontology":"up"}}`。
- `/metrics`：Prometheus 文本格式：
  - `dataagent_requests_total{status="200"}` 计数
  - `dataagent_request_duration_millis_bucket{le="..."}` 直方图（固定桶）
  - `dataagent_gate_blocks_total{reason="..."}`
  - `dataagent_review_verdicts_total{verdict="PASSED"}`
  - `dataagent_ratelimit_rejected_total`、`dataagent_ratelimit_store_errors_total`
- `Metrics` 用 `ConcurrentHashMap<String, LongAdder>`，标签键以固定枚举/常量拼接，避免无界增长
  （标签只来自枚举值，不来自用户输入，否则就是指标基数爆炸 + 泄露）。

## 3. 审计轮转

- 文件名 `yyyy-MM-dd.jsonl`（保持兼容，现有测试依赖）。
- `AuditLog.record` 在跨天时触发 `prune()`；`Wiring`/`main` 启动时也调用一次。
- `prune()`：列出目录内匹配 `\d{4}-\d{2}-\d{2}\.jsonl` 的文件，删除修改时间早于 `now - retentionDays` 的。
- 失败只记 `System.err`，不抛（审计写入不能被清理失败拖垮）。
- 配置：`AUDIT_LOG_RETENTION_DAYS`（默认 30，必须为正）。

## 4. 追踪

```
TraceContext (traceId 32hex, spanId 16hex, sampled)
   ├── fromHeader(traceparent) / newRoot(sampleRate)
   └── childSpan(name) ──> Span(name, spanId, parentSpanId, start, endMillis)
```

- 解析严格：`^(00)-([0-9a-f]{32})-([0-9a-f]{16})-(0[01])$`，全零 trace/span 非法，版本非 00 忽略。
- 非法输入不抛异常：调用方拿到一个全新的根上下文。
- span 收集在 `TraceContext` 的列表里，请求结束时写入审计记录的 `spans` 数组（受采样控制）。
- `X-Request-Id` 与 trace ID 并存：前者是人读的短标识，后者是标准传播格式。

## 5. L3 评测

```java
record L3Case(String id, String question, String metric, String table, int maxSteps,
              List<String> requiredStages, Set<String> requiredHits,
              List<String> requiredGuardrails, String note)

record L3Step(String stage, String action, String detail, long elapsedMillis)

record L3Trajectory(String caseId, List<L3Step> steps, boolean passed, List<String> reasons)
```

- `L3Explorer`：给定用例，产出一串步骤。确定性实现 `ScriptedExplorer` 按用例预置脚本走；
  真实模型实现 `LlmExplorer` 让模型在每步选择一个动作（取数/下钻/汇总），预算耗尽即停。
- `L3Evaluator`：跑用例、做三类断言、写轨迹 JSON 到 `target/eval/l3/`、汇总报告。
- 断言按集合语义：`requiredHits` 用 `trajectory.hits().containsAll(required)`，顺序无关；
  `requiredStages` 用子序列匹配（顺序有关，但不要求连续）。
- 桩用例集必须包含：成功路径、跳步、超预算、边界未触发、空结果如实报告。

## 6. 复核格式重试

- `LlmReviewer.review`：`parse` 失败 → 构造修正提示（含原文摘要 + 解析失败原因 + 严格 JSON 模板）
  → 再调一次 `client.complete` → 再 `parse`。
- 成功：`ReviewOpinion` 理由里加 `review_format_retry=1`。
- 失败：`Verdict.PARTIAL`，理由 `["复核输出无法解析为结构化结论（已重试 1 次）", "原文：..."]`。
- 重试次数为常量 `MAX_FORMAT_RETRIES = 1`，不可配置：再多也只是烧钱。
- 总时间受复核阶段预算约束：重试前检查已用时间，超预算即放弃。

## 风险

| 风险 | 应对 |
|---|---|
| 自研 Redis 客户端有协议缺陷 | 只在用到 4 个命令，全部有集成测试（无 Redis 时跳过并明确提示） |
| 指标标签基数爆炸 | 标签值只允许来自枚举/常量，测试断言不出现用户输入 |
| 桩 L3 与真实模型漂移 | 真实模型模式单独报告，定期人工审阅 |
| 重试增加成本 | 上限为 1，且记录 `review_format_retry` 便于统计 |
| 探针端点信息暴露 | 不返回租户/配置原文，只返回依赖名与 up/down |
