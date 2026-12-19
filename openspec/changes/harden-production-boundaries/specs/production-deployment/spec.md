# Spec Delta

## ADDED Requirements

### Requirement: 分析连接必须只读且受资源上限约束

所有用于分析查询的连接 MUST 被请求为只读，MUST 包括嵌入式数据库。每次执行 MUST 设置查询超时与最大行数，且两者 MUST 可由部署配置覆盖。

应用 MUST NOT 假设连接天然只读：生产 MUST 使用只读数据库账号，并 MUST 在部署文档中写明这一要求。对忽略只读属性的驱动（实测 H2），写操作 MUST 由语句白名单在执行前拒绝。

#### Scenario: 部署配置覆盖上限

- **WHEN** 部署时设置了查询超时与最大行数
- **THEN** 运行中的执行使用这些值

#### Scenario: 写语句不依赖连接属性

- **WHEN** 驱动忽略了只读属性
- **THEN** 写语句仍在执行前被白名单拒绝

### Requirement: 服务必须提供请求标识与审计

服务 MUST 为每个请求返回请求 ID，并 MUST 把该请求的关键信息写入可外部读取的审计日志。审计日志 MUST NOT 包含令牌或密钥。

#### Scenario: 响应带请求 ID

- **WHEN** 调用分析接口
- **THEN** 响应头包含请求 ID
- **AND** 审计日志中能用该 ID 找到对应记录

#### Scenario: 审计不含密钥

- **WHEN** 检查审计日志
- **THEN** 找不到令牌或 API Key 的片段

### Requirement: 服务必须限流

服务 MUST 提供可配置的限流，超出时 MUST 返回 429 并给出重试等待时间。限流 MUST 按租户或令牌区分。

#### Scenario: 超限返回 429

- **WHEN** 同一租户短时间内发送超过限额的请求
- **THEN** 超出部分返回 429

#### Scenario: 其他租户不受影响

- **WHEN** 租户 A 被限流
- **THEN** 租户 B 仍返回 200
