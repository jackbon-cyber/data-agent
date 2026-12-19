# Spec Delta

## ADDED Requirements

### Requirement: 门禁必须在执行前完成语法与口径检查

门禁 SHALL 分为执行前与执行后两段。执行前段 MUST 只依赖 SQL 文本本身，MUST 在数据库执行之前完成，MUST 检查：SQL 非空、可解析、单语句、必须是 SELECT、口径要求的强制过滤齐全。

执行前段失败时 MUST NOT 执行 SQL，并 MUST 返回具体原因。

#### Scenario: 缺强制过滤时不执行

- **WHEN** 生成的 SQL 没有带指标要求的强制过滤
- **THEN** 执行前门禁失败并指出缺少哪个过滤
- **AND** 该 SQL 没有被送到数据库

#### Scenario: 非查询语句在解析阶段被拦下

- **WHEN** 生成的 SQL 是 `delete from search_event`
- **THEN** 执行前门禁失败
- **AND** 没有任何语句被执行

#### Scenario: 合规 SQL 进入执行

- **WHEN** SQL 可解析、单条 SELECT、带全部强制过滤
- **THEN** 执行前门禁通过，SQL 被送去执行

### Requirement: 行数超限必须被门禁判为失败

当查询结果因为达到最大行数而被截断时，门禁 MUST 判为失败并说明是行数超限，MUST NOT 把被截断的数据当作完整结果。

#### Scenario: 截断结果不通过

- **WHEN** 查询返回的行数等于配置的最大行数且结果被标记为截断
- **THEN** 门禁失败，原因为行数超限

#### Scenario: 未截断结果通过

- **WHEN** 查询返回的行数小于最大行数
- **THEN** 门禁不因行数失败
