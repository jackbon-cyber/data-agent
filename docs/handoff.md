# 交接文档 · data-agent

## 一、已确认结论

- 架构：四层可信链路（语义底座 → 生成 → 确定性门禁 → 独立复核 → 评测回流）。
- 核心主张：不追求模型一次做对，而是**做错了能被发现**。
- JDK 21（见 `docs/adr/0001-jdk-21.md`）。
- 规格已归档：`openspec/changes/archive/2026-12-18-add-trustworthy-data-agent`、
  `openspec/changes/archive/2026-12-20-production-readiness-gaps`，
  主规格在 `openspec/specs/`（14 个能力）。
- 主线分支 `master`，远端 `https://github.com/jackbon-cyber/data-agent`（私有）。

## 二、做到哪一步

已完成：

- 全部 6 个能力的主实现（语义、生成、门禁、复核、评测回流、轨迹）。
- 真实模型接入（生成 + 盲审），密钥只来自环境变量。
- 持久化：HikariCP 连接池，H2 / PostgreSQL / MySQL；真实 Postgres 16 验证过。
- 多租户鉴权、租户隔离存储与审批、可启用的 TLS。
- 前端工作台（提问、判定章、条形图、SQL 数据、规则审批）。
- 生产化收尾（`production-readiness-gaps`）：租户一路传到语义层并加了架构守卫；
  复核结论结构化且不再用草稿补齐；运行配置集中校验；请求异常出口、请求体上限与优雅停机。
- 224 条自动化测试通过（`mvn test`，连真实 Postgres 时 0 跳过）；Playwright 前端联调 7/7。
- 文档：`README`、`docs/manual.md`、`docs/modules.md`、`docs/deployment.md`、
  `docs/e2e-verification.md`、`docs/verification-report.md`、`docs/evaluation-report.md`、`GLOSSARY.md`、
  `docs/adr/0003-tenant-context-through-semantic-layer.md`、`docs/adr/0004-independent-structured-conclusion.md`。

## 三、未解决的问题

| 问题 | 影响 | 建议 |
|---|---|---|
| 真实模型至今未产生过失败用例 | 评测集对真实缺陷的区分度未被自然验证（已由注入缺陷的测试证明有区分度） | 扩大用例与难度，长期观察 |
| 复核不给结构化结论时只能是 `PARTIAL` | 真实模型若总是不按 JSON 输出，可信率会被压低 | 观察真实模型的解析成功率，必要时加一次重试 |
| 缺少 L3 开放探索型用例 | 只测了取数与半开放分析 | 增加需要自行决定看什么的题目 |
| 限流是单实例内存态 | 多实例部署时额度按实例翻倍 | 改用 Redis 等共享计数器 |
| 无健康检查端点与指标暴露 | 运维不便 | 增加 `/healthz` 与 `/metrics` |
| 审计日志不轮转 | 长期运行会占满磁盘 | 外部 logrotate，或内置按大小切分 |
| 无分布式追踪 | 跨服务排查困难 | 接入 OpenTelemetry，保留请求 ID 作为关联键 |
| `LoadTest` 的 `catch (RuntimeException)` 只计数不记录原因 | 压测失败时缺少诊断信息 | 记录异常类型或首个堆栈 |
| 前端自动化浏览器测试 | 覆盖主流程 7 条 | 补充错误分支与移动端 |

## 四、下一步

1. 用真实模型跑一次完整场景（需 `LLM_API_KEY`），记录实际耗时与质量。
2. 扩充评测集，特别是 L3 与「结论夸大」类。
3. 若要多实例部署，先解决内存态限流与共享状态。

## 五、相关链接

- 规格：`openspec/specs/`（14 个能力）
- 归档变更：`openspec/changes/archive/2026-12-18-add-trustworthy-data-agent/`、
  `openspec/changes/archive/2026-12-20-production-readiness-gaps/`
- 验证记录：`docs/verification-report.md`、`docs/e2e-verification.md`
- 全分支审查：`docs/review-record.md`
