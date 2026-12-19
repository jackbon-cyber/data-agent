# ADR 0002：只读 SQL 硬边界放在应用层与连接层，而不是只靠 SQL 文本

## 背景

当前 `QueryExecutor.execute()` 使用裸 `createStatement()`，全仓没有 `setQueryTimeout` 与 `setMaxRows`；`DataSources.pooled()` 中 `setReadOnly(kind != Kind.H2)`，H2 数据源不设只读；`AnalysisService.analyze()` 先执行 SQL（`generator.generate()` 内部调用 `executor.execute()`）再跑门禁。一条慢 SQL 或一次大结果集扫描就能拖住请求并打满连接池，而强制过滤缺失的 SQL 已经真实执行过。

## 决策

在四个层面同时施加只读边界，任一层失效时其他层仍然生效：

1. **语句白名单**：解析语法树，只允许单条 SELECT（含 `WITH ... SELECT`），拒绝 DDL/DML/多语句。
2. **连接只读**：所有数据源（含 H2）都设 `readOnly`，只读账号由部署配置负责。
3. **查询超时**：`Statement.setQueryTimeout`，值来自配置。
4. **最大行数**：`Statement.setMaxRows`，值来自配置，同时限制读入内存的行数。

并把门禁拆为执行前与执行后两段，强制过滤检查放在执行前。

## 为什么不选其他方案

| 方案 | 不选的原因 |
|---|---|
| 只加 SQL 文本正则黑名单 | 注释、大小写、CTE、别名都会绕过；与「门禁必须基于语法树」的既有约束矛盾 |
| 只靠只读账号 | 只读账号仍能跑慢查询与大结果集，防不住资源耗尽 |
| 只在网关限流 | 限流防不住单条慢 SQL 打满连接池 |
| 只在 H2 上放开只读 | 演示环境的只读性不该依赖 SQL 本身写对 |

## 后果

- `QueryExecutor` 需要接收配置，构造点（`Wiring`、测试）要同步。
- `AnalysisService` 的步骤顺序改变：门禁的强制过滤检查前移，轨迹需要能表达「执行前被拦下」。
- 已有测试中依赖「先执行再判定」的断言需要按新语义更新。
