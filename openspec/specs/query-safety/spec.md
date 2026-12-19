# query-safety Specification

## Purpose
对任何进入数据库执行的 SQL 施加不可绕过的只读边界，并让门禁在执行之前就能拦下不合规的查询，而不是执行之后才标注。

## Requirements

### Requirement: 只允许单条 SELECT 语句

进入执行的 SQL MUST 被解析为语法树，且 MUST 恰好是一条查询语句。DDL、DML（INSERT/UPDATE/DELETE/MERGE）、事务控制语句与多语句 MUST 被拒绝，且 MUST NOT 到达数据库。

带 `WITH` 的公共表表达式只要最终语句是 SELECT，MUST 被视为合法查询。

#### Scenario: 单条 SELECT 放行

- **WHEN** SQL 是 `select click_uv from search_event`
- **THEN** 语句白名单判定为合法

#### Scenario: CTE 放行

- **WHEN** SQL 是 `with t as (select 1 as x) select x from t`
- **THEN** 语句白名单判定为合法

#### Scenario: UPDATE 被拒绝

- **WHEN** SQL 是 `update search_event set click_uv = 0`
- **THEN** 语句白名单判定为非法，并给出具体原因

#### Scenario: 多语句被拒绝

- **WHEN** SQL 是 `select 1; drop table search_event`
- **THEN** 语句白名单判定为非法
- **AND** 没有任何语句被执行

#### Scenario: 无法解析的 SQL 被拒绝

- **WHEN** SQL 是 `selec from where`
- **THEN** 语句白名单判定为非法，原因是无法解析

### Requirement: 查询必须有超时与行数上限

每次执行 MUST 设置查询超时与最大返回行数，两者 MUST 来自配置，MUST NOT 硬编码在业务代码中。

超时或行数上限触发时 MUST 作为可判定的结果返回（而不是抛出未处理异常），并 MUST 被门禁判为失败。

#### Scenario: 超时导致失败而不是挂起

- **WHEN** 一条查询执行时间超过配置的超时
- **THEN** 执行被数据库中止
- **AND** 结果为失败并带有超时原因

#### Scenario: 行数被截断到上限

- **WHEN** 查询本应返回的行数超过配置的上限
- **THEN** 返回行数不超过上限
- **AND** 结果标记为被截断

#### Scenario: 配置值可覆盖

- **WHEN** 配置中把超时改为另一个正值
- **THEN** 执行时使用新的值

### Requirement: 只读是纵深防御，强制执行边界是语句白名单

所有用于分析查询的连接 SHALL 被请求为只读，包括嵌入式数据库。只读数据库账号 MUST 由部署配置提供，应用 MUST NOT 假设连接天然只读。

由于部分驱动（实测 H2 2.2.224）忽略只读属性并允许在只读连接上写入，应用 MUST NOT 把连接属性当作唯一防线：写操作 MUST 在到达数据库之前由语句白名单拒绝。

#### Requirement 的验证事实（嵌入式数据库）

- **GIVEN** H2 2.2.224 的连接
- **WHEN** 设置只读后执行写入
- **THEN** 实测写入仍然成功，因此必须依赖白名单

#### Scenario: 写语句在到达数据库前被拒绝

- **WHEN** SQL 是 `delete from search_event`
- **THEN** 语句白名单判定为非法
- **AND** 该语句不会被执行

#### Scenario: 关系型数据库使用只读账号

- **WHEN** 部署指向 PostgreSQL 或 MySQL
- **THEN** 部署文档要求使用只读账号
- **AND** 连接池以只读方式创建连接

### Requirement: 门禁分为执行前与执行后两段

门禁 MUST 拆成两段，且执行前门禁 MUST 在数据库执行之前完成：

- 执行前：SQL 非空、可解析、单语句、必须是 SELECT、口径要求的强制过滤齐全。
- 执行后：执行成功、结果非空、行数未超限。

执行前门禁失败时 MUST NOT 执行 SQL。

#### Scenario: 缺强制过滤时不执行

- **WHEN** SQL 缺少口径要求的强制过滤
- **THEN** 执行前门禁失败
- **AND** SQL 没有被送到数据库

#### Scenario: 执行后才判空结果

- **WHEN** SQL 合规但返回零行
- **THEN** 执行后门禁失败，原因为结果为空

#### Scenario: 两段门禁都通过才可信

- **WHEN** 执行前与执行后门禁都通过
- **THEN** 该次执行的门禁判定为通过
