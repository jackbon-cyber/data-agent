# request-observability Specification

## Purpose
让每一次请求都可被追溯、可被审计、可被限速：每个请求有唯一标识并可贯穿日志，关键动作有可外部读取的审计记录，突发流量有按主体区分的上限，敏感凭据绝不落盘。

## Requirements

### Requirement: 每个请求有唯一请求 ID

每个进入服务的请求 MUST 被分配一个请求 ID。若调用方提供了合法的请求 ID，MUST 复用；否则 MUST 生成。请求 ID MUST 写入响应头，并 MUST 出现在该请求的每一条审计记录中。

#### Scenario: 自动生成请求 ID

- **WHEN** 请求没有提供请求 ID
- **THEN** 响应头包含一个非空的请求 ID

#### Scenario: 复用调用方提供的请求 ID

- **WHEN** 请求头提供了请求 ID
- **THEN** 响应头返回同一个请求 ID

#### Scenario: 审计记录能按请求 ID 串联

- **WHEN** 一次分析请求完成
- **THEN** 该请求的全部审计记录共享同一个请求 ID

### Requirement: 关键动作写入审计日志

服务 MUST 为每次分析请求写一条审计记录，至少包含：时间、请求 ID、租户、指标、SQL、门禁判定、
复核判定、是否可信、耗时、结果码。令牌、API Key 等敏感信息 MUST NOT 出现在审计日志中。

审计日志 MUST 可被外部读取（落盘到文件），MUST NOT 只存在于内存。
审计日志 MUST 有轮转与留存策略：按时间切分，并 MUST 按配置的留存天数清理过期文件，
MUST NOT 无限增长。清理 MUST 只针对自身命名模式的文件。

#### Scenario: 成功请求留下审计记录

- **WHEN** 一次分析请求返回 200
- **THEN** 审计日志中有一条对应记录，包含租户与判定结果

#### Scenario: 失败请求也留下记录

- **WHEN** 一次分析请求返回 400 或 500
- **THEN** 审计日志中有一条对应记录，包含结果码与原因

#### Scenario: 令牌不入日志

- **WHEN** 请求携带令牌
- **THEN** 审计日志中不包含该令牌的任何片段

#### Scenario: 过期审计文件被清理

- **WHEN** 审计目录中存在超过留存天数的审计文件，并发生一次写入或启动
- **THEN** 过期文件被删除，未过期文件保留

#### Scenario: 清理不误删其他文件

- **WHEN** 审计目录中存在非审计命名的文件
- **THEN** 该文件不被删除

### Requirement: 请求按主体限流

服务 MUST 对请求限流，速率 MUST 可配置。超出限额时 MUST 返回 429，并 MUST 在响应头给出重试等待时间。
限流 MUST 按租户或令牌区分，一个主体的突发 MUST NOT 耗尽另一个主体的额度。

限流计数 MUST 落在可插拔的存储上：多实例部署共享同一份额度时，MUST 使用共享存储（如 Redis），
MUST NOT 让额度随实例数线性放大。存储 MUST 由配置显式选择，内存实现只允许用于单实例与测试。
共享存储不可用时 MUST 放行请求（fail-open）并 MUST 记录可观测的计数，MUST NOT 静默失效，
也 MUST NOT 因限流存储故障而使全部请求失败。

#### Scenario: 超限返回 429

- **WHEN** 同一主体在窗口内请求数超过限额
- **THEN** 返回 429
- **AND** 响应头包含重试等待时间

#### Scenario: 限流互不影响

- **WHEN** 租户 A 已被限流
- **THEN** 租户 B 的请求仍然正常处理

#### Scenario: 未鉴权请求不计入租户额度

- **WHEN** 请求没有合法令牌
- **THEN** 返回 401，且不消耗任何租户的额度

#### Scenario: 两个实例共享同一份额度

- **WHEN** 两个服务实例连到同一个共享限流存储，额度为 N
- **THEN** 合计第 N+1 次请求被拒绝，而不是每个实例各允许 N 次

#### Scenario: 存储故障时放行并可观测

- **WHEN** 共享限流存储不可用
- **THEN** 请求被正常处理而不是被拒绝
- **AND** 指标中的限流存储错误数增加

### Requirement: 追踪上下文必须传播

服务 MUST 接受并解析 W3C `traceparent` 请求头；请求未携带时 MUST 生成合法的追踪上下文。
响应头 MUST 回写 `traceparent`，且 MUST 与请求 ID 一起写入审计记录。
请求头格式非法时 MUST 忽略并重新生成，MUST NOT 因请求头而拒绝请求。

#### Scenario: 复用调用方的 trace ID

- **WHEN** 请求携带合法的 `traceparent`
- **THEN** 响应头中的 trace ID 与请求一致

#### Scenario: 非法 traceparent 不影响请求

- **WHEN** 请求携带格式错误的 `traceparent`
- **THEN** 请求被正常处理，响应头给出新生成的合法 traceparent

### Requirement: 关键阶段必须记录 span

意图解析、SQL 执行、门禁检查与复核 MUST 各自记录一个 span，包含名称、起止时间与耗时。
span MUST 随审计记录落盘，MUST 可据此定位最慢阶段。采样关闭时 MUST 仍传播 trace ID，只是不记录 span。

#### Scenario: 审计记录包含阶段耗时

- **WHEN** 一次分析请求完成
- **THEN** 审计记录中可读出各阶段的名称与耗时

#### Scenario: 可定位最慢阶段

- **WHEN** 某阶段明显慢于其他阶段
- **THEN** 依据 span 耗时即可识别出它
