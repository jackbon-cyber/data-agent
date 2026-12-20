# Design

## Context

见 `proposal.md` 的 Why。当前状态与约束（只列影响做法的部分）：

- `AnalysisService.analyze(question, metric, table, dimension, filters)` 不接收租户；
  `SemanticRegistry` 已有按租户重载，但线上只调用无租户版本。
- `LlmReviewer` 只返回文本，`ReviewOpinion.structured` 恒为 `null`；
  `AnalysisService` 用草稿字段补齐独立结论后再比较。
- `AnalysisServer.main` 只读 `API_TOKENS`、`API_TOKEN`、`FEEDBACK_DB`；
  `AUDIT_LOG_DIR`、`RATE_LIMIT_PER_MINUTE` 由构造器默认值写死（`target/audit`、60）。
- `DataSources.fromEnvironment()` 把连接池上限写死为 H2=10、其他=20。
- `handleAnalyze` 只捕获 `IllegalArgumentException`；`stop()` 调 `HttpServer.stop(0)`。

## Goals / Non-Goals

**Goals**

- 租户成为在线路径的必填上下文，并有一道测试防止回归。
- 独立复核结论不再由草稿补齐，比较双向。
- 文档宣称的配置项全部生效，且非法值启动即失败。
- 请求失败一定有响应 + 审计；停机不截断在途请求。

**Non-Goals**

- 不做 L3 评测执行器与待审用例入评测（下一变更）。
- 不做分布式限流（多实例共享额度）。
- 不做健康检查端点、指标暴露与打包工程化。
- 不改变 `POST /api/analyze` 的请求契约。

## Decisions

| 决策点 | 选项 | 选定 | 理由 | 不选其他选项的原因 |
|---|---|---|---|---|
| 租户传递 | ThreadLocal / 显式参数 / 每租户对象图 | **显式参数** | 编译期迫使调用方传，测试可直接断言 | ThreadLocal 在线程池里会串租户；每租户对象图会复制连接池与审计 |
| 租户缺失时 | 回落 default / 拒绝 | **拒绝** | 静默回落正是当前缺陷的成因 | 回落会让隔离看起来成立 |
| 防回归 | 约定 + 注释 / 架构测试 | **架构测试** | 约定会腐化，测试不会 | 只写约定，下次重构就回到旧路 |
| 复核结构化 | 提示词要 JSON / 代码侧兜底 / 两者都做 | **提示词要 JSON + 解析失败判 PARTIAL** | 模型输出不可靠，必须有失败语义 | 用草稿兜底会破坏独立性 |
| 比较方向 | 单向（复核键）/ 双向 | **双向** | 单向漏掉「草稿多算了一个指标」 | 单向实现更简单但会放过虚增 |
| 配置入口 | 各处 `getenv` / 统一 `RuntimeConfiguration` | **统一对象** | 文档与代码一致性可被一条测试证明 | 分散读取无法保证「文档宣称=真的生效」 |
| 配置非法值 | 取默认 / 拒绝启动 | **拒绝启动** | 错配置启动比不启动更危险 | 静默取默认会让运维以为配置生效 |
| 停机 | `stop(0)` / 宽限期 | **宽限期** | 滚动发布不能截断在途请求 | 立即停止会丢响应 |
| 请求体上限 | 不限 / 读取时限制 | **读取时限制** | 超限必须不进入业务 | 先全读再校验等于没防住内存 |

## Risks / Trade-offs

- [签名变更波及大量测试] → 先保留旧的五参重载并委托到新方法，再逐个迁移，最后删除旧重载。
- [架构测试过于宽泛导致误报] → 只扫描 `web`、`generate`、`intent`、`semantic` 在线包，并允许显式标注的演示/评测调用点。
- [模型结构化输出解析失败率上升] → 解析失败判 `PARTIAL` 并附原始片段，不静默放行。
- [宽限期使测试变慢] → 宽限期可注入，测试用极短值。
- [请求体上限影响正常大请求] → 默认值明显高于正常分析请求（如 1 MiB），并可配置。

## Migration Plan

1. 新增 `RuntimeConfiguration`，先用默认值装配，行为不变。
2. `AnalysisService` 增加租户参数，旧重载委托；迁移调用点。
3. 复核结构化与双向比较；旧文本比较签名保留并标注 `@Deprecated`。
4. `main` 改用 `RuntimeConfiguration`，删除写死常量。
5. 统一异常出口、请求体上限、优雅停机。
6. 全量测试 + 真实 Postgres 端到端 + Playwright。

回滚：每一步都是独立提交，可按提交回退；配置项新增但保留默认值，旧部署不改环境变量仍可启动。

## Open Questions

无。
