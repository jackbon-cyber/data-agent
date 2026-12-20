# Tasks

## 1. 共享限流

- [x] 1.1 新增 `RateLimitStore` 接口与 `RateLimitDecision`（放行、剩余、重试毫秒）
- [x] 1.2 实现 `InMemoryRateLimitStore`：固定窗口，窗口起点由时间计算（跨实例一致）
- [x] 1.3 实现最小 RESP 客户端 `RedisConnection`（AUTH / PING / INCR / PEXPIRE，带超时）
- [x] 1.4 实现 `RedisRateLimitStore`：INCR + 首次 PEXPIRE
- [x] 1.5 改造 `RateLimiter` 只依赖存储接口；存储异常时 fail-open 并计数
- [x] 1.6 `RuntimeConfiguration` 增加 `RATE_LIMIT_BACKEND`、`REDIS_URL`、`REDIS_TIMEOUT_MILLIS` 并校验
- [x] 1.7 测试：两个限流器共享同一存储时合计额度不翻倍；存储故障时放行且计数增加

## 2. 健康检查与指标

- [x] 2.1 新增 `Metrics`：并发安全的计数器与固定桶直方图，标签只来自常量/枚举
- [x] 2.2 新增 `/healthz`：不依赖任何外部资源
- [x] 2.3 新增 `/ready`：逐项检查数据库与本体，不可用返回 503 并给出原因
- [x] 2.4 新增 `/metrics`：Prometheus 文本格式输出
- [x] 2.5 在分析入口接入指标：请求数、状态码、耗时、门禁拦截、复核判定、限流
- [x] 2.6 测试：依赖故障时存活仍 200 就绪 503；指标不含租户/SQL/令牌；并发计数准确

## 3. 审计轮转

- [x] 3.1 `AuditLog` 增加 `prune()`：只删自身命名模式、超过留存天数的文件
- [x] 3.2 跨天写入时与启动时触发清理；清理失败只告警不抛
- [x] 3.3 `RuntimeConfiguration` 增加 `AUDIT_LOG_RETENTION_DAYS`（默认 30，必须为正）
- [x] 3.4 测试：过期文件被删、未过期保留、其他命名文件不被动

## 4. 追踪

- [x] 4.1 新增 `TraceContext` 与 `Span`：解析/生成 `traceparent`，严格的十六进制与长度校验
- [x] 4.2 非法请求头忽略并重新生成，不拒绝请求
- [x] 4.3 在意图解析、SQL 执行、门禁、复核四处开子 span
- [x] 4.4 响应头回写 `traceparent`；审计记录写入 trace/span 与阶段耗时
- [x] 4.5 `RuntimeConfiguration` 增加 `TRACING_SAMPLE_RATE`（0..1）
- [x] 4.6 测试：复用调用方 trace ID、非法头被忽略、审计含阶段耗时

## 5. L3 开放探索评测

- [x] 5.1 新增 `L3Case`、`L3Step`、`L3Trajectory` 记录类型
- [x] 5.2 新增 `L3Explorer` 接口与确定性实现 `ScriptedExplorer`
- [x] 5.3 新增 `LlmExplorer`：真实模型每步选动作，受预算约束（由配置开启）
- [x] 5.4 新增 `L3Evaluator`：三类轨迹断言（结构子序列、内容集合、边界触发）+ 预算检查
- [x] 5.5 轨迹写文件到 `target/eval/l3/`，报告含 L3 通过率与平均步数
- [x] 5.6 用例集覆盖：成功路径、跳步、超预算、边界未触发、空结果如实报告
- [x] 5.7 真实模型结果与确定性结果分开报告
- [x] 5.8 测试：五类用例各自的通过/失败判定正确

## 6. 复核格式重试

- [x] 6.1 `LlmReviewer` 解析失败时做一次带错误说明的重试（常量上限 1）
- [x] 6.2 重试成功时在理由里记录 `review_format_retry=1`
- [x] 6.3 重试仍失败判 `PARTIAL`，理由写明不可解析并附原文摘要
- [x] 6.4 不放宽解析器：不从散文里猜数值（补一条反证测试）
- [x] 6.5 测试：首次失败二次成功、两次都失败、最多调用两次

## 7. 收尾

- [x] 7.1 `docs/deployment.md` 等文档同步新增环境变量与探针端点
- [x] 7.2 全量单元/集成测试通过
- [x] 7.3 端到端验证（`verify-e2e.js`）与前端 Playwright 验证通过
- [x] 7.4 `openspec validate production-ops-eval-hardening --strict` 通过
- [ ] 7.5 归档变更并推送
