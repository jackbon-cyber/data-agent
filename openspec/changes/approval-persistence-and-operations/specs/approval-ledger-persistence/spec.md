# Spec Delta

## ADDED Requirements

### Requirement: 审批账本必须跨重启持久化

`ApprovalLedger` 持久化实例 SHALL 将每条记录（幂等键、描述、状态、审批人、原因、history）写入 `FeedbackStore` 的 `approval_record` 表；状态变更（提交/批准/拒绝/撤销）MUST 先落库成功再更新内存，落库失败不得改变内存状态。实例构造时 MUST 加载既有记录并保持提交顺序。

#### Scenario: 重启后记录与追溯链恢复

- **WHEN** 账本中存在已批准记录，进程重启后用同一 `FEEDBACK_DB` 重新构造持久化账本
- **THEN** 该记录状态仍为 APPROVED，`effectiveDescriptions()` 包含其描述，`history` 完整保留

#### Scenario: 落库失败不改变内存状态

- **WHEN** 批准操作落库失败
- **THEN** 内存中该记录仍为 PENDING，不出现「已批准但未落库」状态

### Requirement: 内存账本保持兼容

无参构造的 `ApprovalLedger` SHALL 保持纯内存行为，既有调用方（测试、`FeedbackLoop` 默认构造）无需改动。

#### Scenario: 内存实例行为不变

- **WHEN** 使用无参构造的账本提交并批准记录
- **THEN** 幂等、生效集合与撤销语义与变更前一致
