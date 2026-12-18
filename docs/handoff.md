# 交接文档 · data-agent

## 一、已确认结论

- 架构：四层可信链路（语义底座 → 生成 → 确定性门禁 → 独立复核 → 评测回流）。
- 核心主张：不追求模型一次做对，而是**做错了能被发现**。
- JDK 21（见 `docs/adr/0001-jdk-21.md`）。
- 规格已归档：`openspec/changes/archive/2026-12-18-add-trustworthy-data-agent`，
  主规格在 `openspec/specs/`（6 个能力）。
- 主线分支 `master`，远端 `https://github.com/jackbon-cyber/data-agent`（私有）。

## 二、做到哪一步

已完成：

- 全部 6 个能力的主实现（语义、生成、门禁、复核、评测回流、轨迹）。
- 真实模型接入（生成 + 盲审），密钥只来自环境变量。
- 持久化：HikariCP 连接池，H2 / PostgreSQL / MySQL；真实 Postgres 16 验证过。
- 多租户鉴权、租户隔离存储与审批、可启用的 TLS。
- 前端工作台（提问、判定章、条形图、SQL 与数据、规则审批）。
- 117 条自动化测试通过（`mvn clean test`）。
- 文档：`README`、`docs/manual.md`、`docs/modules.md`、`docs/deployment.md`、
  `docs/e2e-verification.md`、`docs/verification-report.md`、`docs/evaluation-report.md`、`GLOSSARY.md`。

## 三、未解决的问题

| 问题 | 影响 | 建议 |
|---|---|---|
| 真实模型至今未产生过失败用例 | 评测集对真实缺陷的区分度未被自然验证（已由注入缺陷的测试证明有区分度） | 扩大用例与难度，长期观察 |
| 结论比较是启发式（数字是否出现） | 不是语义等价，可能漏判措辞型夸大 | 引入结构化结论（数字 + 单位 + 方向）再比对 |
| 缺少 L3 开放探索型用例 | 只测了取数与半开放分析 | 增加需要自行决定看什么的题目 |
| 无速率限制、无审计日志 | 生产风险 | 网关层限流；审计日志需自行加 |
| 无健康检查端点 | 运维不便 | 暂用 `GET /api/ontology` 探活 |
| 连接池上限写死 | 不可按部署调整 | 引入环境变量 |
| `LoadTest` 的 `catch (RuntimeException)` 只计数不记录原因 | 压测失败时缺少诊断信息 | 记录异常类型或首个堆栈 |
| 前端无浏览器级自动化测试 | 交互回归风险 | 本次已手工驱动浏览器实测通过；要可回归需引入 Playwright |

## 四、下一步

1. 用真实模型跑一次完整场景（需 `LLM_API_KEY`），记录实际耗时与质量。
2. 扩充评测集，特别是 L3 与「结论夸大」类。
3. 若要多实例部署，先解决内存态限流与共享状态。

## 五、相关链接

- 规格：`openspec/specs/`
- 归档变更：`openspec/changes/archive/2026-12-18-add-trustworthy-data-agent/`
- 验证记录：`docs/verification-report.md`、`docs/e2e-verification.md`
- 全分支审查：`docs/review-record.md`
