# Proposal

## Why

跨仓接入（ADR-006）已把 P2 审批账本经 HTTP 暴露给 agentos-platform，但账本仍是纯内存 `LinkedHashMap`：进程重启后全部审批记录与 `history` 追溯链丢失，E2E 已实测复现。审批是「先审后效」的唯一守门点，丢失记录意味着已批准规则失效、待审规则消失，人工审批结论不可追溯。

## What Changes

- `FeedbackStore` 新增 `approval_record` 表（幂等键主键），提供保存/加载审批记录的方法，与既有错题/规则表共用同一 H2 文件与租户隔离口径。
- `ApprovalLedger` 支持注入 `FeedbackStore` 构造持久化实例：构造时加载既有记录，后续每次状态变更先落库再更新内存；无参构造保持纯内存语义（兼容既有测试与 `FeedbackLoop` 默认路径）。
- `AnalysisServer` 默认装配改为持久化账本（与 `FeedbackStore` 共用 `FEEDBACK_DB` 路径），`/api/platform/approvals*` 与本地反馈共用同一实例。

## Non-goals

- 不切换到外部数据库（PostgreSQL/MySQL）：沿用既有 H2 文件存储模式，后续可另行变更。
- 不改变审批状态机、幂等键结构与 HTTP 协议形状。
- 不处理 agentos 侧 tickets 持久化（见 agentos-platform 的 `approval-operations` 变更）。

## Impact

- 代码：`store/FeedbackStore`、`feedback/approval/ApprovalLedger`、`web/AnalysisServer`。
- 兼容性：无参 `ApprovalLedger()` 行为不变；持久化实例重启后记录、状态与 history 完整恢复；旧库自动建表（`create table if not exists`）。
