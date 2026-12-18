# Design

## 目标

在独立仓库 `data-agent` 中实现一套可验证的可信数据分析骨架：
模型负责理解与编排，代码负责计算与校验，复核必须独立。

## 分层（单向依赖）

```text
semantic  ←  generate  ←  gate  ←  verify  ←  feedback
```

- `semantic`：对象、关系（粒度/基数）、指标口径。
- `generate`：意图解析 → 语义装配 → SQL 生成 → 执行 → 草稿结论。
- `gate`：纯代码检查，不依赖任何模型。
- `verify`：盲审，输入受限。
- `feedback`：错题集与回补。

依赖只向内：`feedback` 可以引用前面各层的产物，`semantic` 不知道门禁存在。

## 包结构

```text
com.example.dataagent
├── semantic/   OntologyObject, Relationship, MetricDefinition, SemanticRegistry, ContextAssembler
├── generate/   QueryIntent, IntentParser, SqlGenerator, QueryExecutor, AnalysisArtifact
├── gate/       GateCheck, GateResult, SqlGate, AstFilters
├── verify/     BlindReviewInput, Verdict, BlindReviewer
├── feedback/   CaseRecord, EvaluationSet, RulePatch
└── demo/       DemoScenario（H2 制造业与搜索 CTR 场景）
```

## 关键设计决定

### 1. 门禁用 AST，不用正则

`JSqlParser` 解析后遍历，收集所有 `WHERE`/`JOIN ON`/`HAVING` 及 CTE、子查询里的谓词。
注释天然不在 AST 里，因此「注释里的过滤不算数」自动成立。

判定某个强制过滤是否存在：检查谓词中是否出现该过滤所涉及的列与常量组合。

### 2. 盲审输入是受限类型

`BlindReviewInput` 只有四个字段。生成者的 `AnalysisArtifact` 持有结论与推理，
但构造盲审输入时只取那四样。**类型上就传不过去**，不是靠约定。

### 3. 三级判定是枚举

`Verdict { PASSED, PARTIAL, FAILED }`，不提供 `boolean` 转换。

### 4. 示例数据用 H2

制造业：`factory_order`、`production_line`、`line_output`（良品/不良品）、`line_downtime`。
搜索：`search_event`（曝光/点击）、`merchant`，含 `is_test_account` 与 `is_invalid_traffic` 标志，
用于演示「强制过滤」。

### 5. 生成与复核是可替换接口

`SqlGenerator` 与 `BlindReviewer` 都是接口。示例用确定性实现（按意图映射模板），
因此测试可复现，也不假装调用了大模型。

## 测试策略

| 层 | 正常路径 | 失败路径 |
|---|---|---|
| semantic | 指标带过滤、关系带粒度 | 缺粒度被拒绝 |
| generate | 产物齐全 | 执行失败不产出结论 |
| gate | 合规查询通过 | 空结果、缺过滤、执行失败、注释里的过滤、别名大小写 |
| verify | 通过 | 部分通过、失败、输入隔离 |
| feedback | 错题入集并回补 | 无基线不可比 |
| 端到端 | 提问到可信报告 | 门禁关闭时错报增加、复核关闭时夸大被放行 |
