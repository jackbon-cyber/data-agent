# Spec Delta

## ADDED Requirements

### Requirement: 评测必须按难度分层并分别可见

评测 SHALL 沿用既有难度口径（L1 封闭取数、L2 半开放分析、L3 开放探索）。报告 MUST 分别给出每个难度的通过率，MUST NOT 只给一个合并数字。

L3（开放探索）用例 MUST 使用真实数据库与真实 HTTP 入口。

#### Scenario: 报告按难度分层

- **WHEN** 运行全部评测
- **THEN** 报告包含 L1、L2、L3 三个通过率

#### Scenario: L3 走真实入口

- **WHEN** 执行一条 L3 用例
- **THEN** 请求经由真实 HTTP，而不是直接调用服务方法

### Requirement: 回流必须先进入待审状态

失败回流产生的评测用例 SHALL 先进入待审状态，MUST 经过人工审批后才参与通过率计算。MUST NOT 自动加入必过用例集，MUST NOT 自动修改指标口径。

#### Scenario: 待审用例不计分

- **WHEN** 一条新回流的用例尚未审批
- **THEN** 它不出现在通过率的分母里

#### Scenario: 审批后计分

- **WHEN** 管理员批准该用例
- **THEN** 它进入用例集并在下一次评测中计分

### Requirement: 基线必须包含盲审步骤

基线评测的轨迹重建 MUST 包含盲审与结论比对，MUST NOT 止于强制过滤检查。

#### Scenario: 基线轨迹含盲审

- **WHEN** 一条基线用例执行完成
- **THEN** 其轨迹包含盲审与结论比对两个步骤
