# operational-endpoints Specification

## Purpose
TBD - created by archiving change production-ops-eval-hardening. Update Purpose after archive.

## Requirements

### Requirement: 存活与就绪必须分开

服务 MUST 提供两个独立的探针端点：存活端点只回答「进程能否处理请求」，就绪端点回答「依赖是否可用」。
存活端点 MUST NOT 依赖数据库、本体文件或任何外部资源。就绪端点在依赖不可用时 MUST 返回 503，
并 MUST 逐项给出不可用的依赖。两个端点 MUST NOT 需要鉴权。

#### Scenario: 依赖故障不影响存活

- **WHEN** 数据库不可用或本体加载失败
- **THEN** 存活端点仍返回 200
- **AND** 就绪端点返回 503 并指出是哪一项不可用

#### Scenario: 就绪端点在正常时返回 200

- **WHEN** 数据库可连接且本体已加载
- **THEN** 就绪端点返回 200

#### Scenario: 业务接口不再充当探活

- **WHEN** 部署需要配置探针
- **THEN** 存在专用的探针端点，本体接口只作为业务接口使用

### Requirement: 指标必须可被外部抓取

服务 MUST 暴露指标端点，使用纯文本可解析格式，至少包含：请求总数（按状态码）、请求耗时分布、
门禁拦截数（按原因）、复核判定数（按结论）、限流拒绝数与限流存储错误数。
指标端点 MUST NOT 需要鉴权，且 MUST NOT 包含租户名、SQL、令牌或任何行级数据。

#### Scenario: 一次请求后计数增加

- **WHEN** 完成一次分析请求
- **THEN** 指标中对应状态码的请求计数增加，耗时分布被记录

#### Scenario: 限流拒绝被计数

- **WHEN** 请求因超限返回 429
- **THEN** 指标中限流拒绝数增加

#### Scenario: 指标不泄露业务数据

- **WHEN** 抓取指标端点
- **THEN** 输出中不包含租户名、SQL 原文或令牌

### Requirement: 指标读取必须并发安全

指标 MUST 在并发请求下正确累加，MUST NOT 丢失计数或抛出并发异常。

#### Scenario: 并发请求下计数准确

- **WHEN** 多个线程同时记录同一指标
- **THEN** 最终计数等于记录次数之和
