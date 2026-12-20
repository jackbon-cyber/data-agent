# ADR 0003：租户上下文必须进入语义层，而不是只在入口鉴权

## 背景

`AnalysisServer` 在入口用 `TenantAuth` 校验令牌并得到租户，但租户随后被丢弃：
`AnalysisService.analyze(...)` 的签名里没有租户参数，`GeneratorAgent`、
`IntentResolver`、`ContextAssembler` 都只调用 `SemanticRegistry` 的无租户重载，
最终一律落到 `DEFAULT_TENANT`。

结果是 `SemanticRegistry` 里按租户分区的实现与单测都在，线上却从未被使用：
多租户只在「谁能调用」这一层成立，在「能看到什么口径与列名」这一层不成立。

## 决策

1. `AnalysisService.analyze` 增加租户参数（放在首位），并把它传给意图解析、
   上下文装配、指标解析三处所有元数据读取。
2. `SemanticRegistry` 的无租户重载保留，但仅供演示、评测与旧测试使用；
   在线路径不得调用它们。用一条架构测试固定这一点。
3. 租户为空或空白时直接拒绝请求（`IllegalArgumentException`），
   不得回落到 `default`。

## 为什么不选其他方案

| 方案 | 不选的原因 |
|---|---|
| 用 `ThreadLocal` 存放当前租户 | 隐式上下文难测试、易在线程池里串租户；显式参数能在编译期迫使调用方思考 |
| 保持现状，只依赖入口鉴权 | 元数据全局共享时，一个租户可以借用另一个租户的口径与列名，等于没有隔离 |
| 为每个租户构造一套完整对象图 | 生命周期与资源（连接池、审计）会被复制多份，运维不可控 |

## 后果

- 所有调用 `AnalysisService.analyze` 的生产与测试代码需同步改签名。
- 意图解析器需要租户才能列出该租户可见的指标与列。
- 演示与评测继续使用 `default` 租户，行为不变。
