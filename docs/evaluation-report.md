# 可信数据分析 Agent · 技术评估报告

> 评估对象：文章《让数据分析 Agent 说真话：本体做底座、双 Agent 做校验、评测做闭环》
> 评估依据：本工作区 `ontology-platform`、`agent-platform`、`rsi-loop` 的实际代码结构（已逐一核对目录与模块）
> 日期：2026-12-18

## 一、结论

**可实现。** 但必须分清两件事：文章的四层里，三层是架构问题，一层是数据问题。

- 架构上：本工作区已有本体、指标、语义查询、上下文包、BI 取数骨架与 RSI 评测闭环，可复用的是**骨架与契约**，不是具体业务表。
- 真正的缺口只有两处：**运行时确定性门禁**、**盲审的上下文物理隔离**。
- 最难且不在代码里的：**数据层粒度**。文章原话「下层没处理好，上层只会把错误包装得更规范」。

## 二、四层对照

| 层 | 现有资产 | 判断 |
|---|---|---|
| 01 语义底座 | `ontology-platform`：`platform-model`（对象/关系/粒度）、`platform-logic`（`MetricEngine`、`RuleEngine`、`StateMachineEngine`）、`platform-runtime`（`SemanticQuery`、`GraphQueryService`）、`platform-context`（`ContextPipeline` 按需召回） | **已有**，且关系层要求粒度与基数约束，正合「契约而非文档」 |
| 02 生成与执行 | `agent-platform-bi`：`SemanticLayer`、`OntologySemanticLayer`、`SqlGenerator`、`SemanticQueryResolver`、`QueryConfidence`、`ReadOnlyGuard`、`CausalLanguageGuard` | **骨架已有** |
| 03 确定性门禁 | 仅测试期约束（`GeneratedSqlExecutionTest`、`ReadOnlyAccountGuard`） | **缺口**：无运行时门禁引擎 |
| 04 独立复核 | `platform-agent` 仅 `McpServer`/`AgentRegistry`；`agent-platform` 有 `SubAgentExecutorPort` 派发契约 | **缺口**：无「只传四样材料」的隔离机制 |
| 评测闭环 | `rsi-loop`：四条件判定、五类归因、名额三分、冻结集门禁 | **已有**，可直接复用 |

## 三、必须补的四块

| 缺口 | 为什么是硬缺口 | 落点 |
|---|---|---|
| 运行时门禁 | 文章：关掉门禁错报率暴涨。现只有测试期约束 | 本变更的 `gate` 层 |
| 盲审隔离 | 「只给四样材料」必须物理隔离，不能靠提示词 | 本变更的 `verifier` 层 |
| 错题回流 | 文章说这是最关键的位置，多数方案漏掉 | 本变更的 `feedback` 层 |
| 数据层粒度 | 关联键不去重会行数膨胀，过滤遗漏口径悄悄变 | 示例数据集与口径定义 |

## 四、风险

| 风险 | 说明 | 应对 |
|---|---|---|
| 引用他人数字 | 文章的 85% 完成率、8.3% 幻觉率来自特定场景，不可外推 | 先建自己的基线表，不引用这些数字 |
| 门禁规则太死/太松 | 正则匹配会误杀，规则过松则漏检 | 用 AST 解析，规则与口径同版本 |
| 复核走过场 | 自检若共享推理链等于没审 | 物理隔离输入；用「关掉 Verifier 质量是否下降」自检 |
| 本体成为静态文档 | 只做约束与上下文，没做沉淀池 | 回流通道必须存在 |

## 五、结论性建议

先在**一个场景**上证明「可信」（门禁 + 盲审 + 三级判定），再平台化。顺序不可颠倒：先门禁，再复核，最后自动化。
