# ADR 0005：限流计数必须可插拔并落在共享存储上

## 背景

`RateLimiter` 目前是单实例内存里的固定窗口计数器。多实例部署时每个实例各有一份额度，
实际可用额度等于「配置值 × 实例数」，限流在最需要它的横向扩容场景下失效。
项目刻意保持零重依赖（无 Spring），也没有任何 Redis 客户端。

## 决策

1. 抽出 `RateLimitStore` 接口：`hit(key, windowStart, limit)` 返回是否放行与剩余额度。
2. 默认实现 `InMemoryRateLimitStore`（保留现有固定窗口语义），只用于单实例与测试。
3. 提供 `RedisRateLimitStore`，用 `INCR` + `EXPIRE` 原子计数；Redis 客户端通过 `RuntimeConfiguration`
   的 `REDIS_URL` 启用，未配置时回落到内存实现并在启动日志里明确告警。
4. `RateLimiter` 只依赖接口，不感知具体存储；配置 `RATE_LIMIT_BACKEND=memory|redis` 显式选择。
5. 存储不可用时**放行并记录指标**（fail-open），而不是拒绝全部请求：限流是保护措施，
   不是鉴权，不应因缓存故障导致全站不可用。该取舍写入指标 `ratelimit_store_errors_total`。

## 为什么不选其他方案

| 方案 | 不选的原因 |
|---|---|
| 只做 Redis 实现 | 开发与单元测试需要外部依赖，且现有部署不一定有 Redis |
| 复用业务数据库做计数 | 每次请求写库，把限流变成数据库热点；且业务库故障会连带限流故障 |
| 保持内存态只补文档 | 额度按实例翻倍的缺陷仍然存在，文档说明不能替代修复 |

## 后果

- `REDIS_URL` 未配置时行为与今天一致，向后兼容。
- 需要新增一个极小的 Redis 客户端（RESP 协议 inline/bulk 子集），或引入轻依赖；优先自研以保持零重依赖。
- fail-open 必须可观测，否则限流失效将无人知晓。
