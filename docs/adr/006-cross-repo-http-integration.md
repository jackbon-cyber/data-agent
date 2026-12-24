# ADR-006：P0/P1/P2 跨平台 HTTP 接入（零配置 + 最小装配层）

## 状态

已实施（2026-12-23）。

## 背景

P0（统一语义层契约）、P1（共享 AST 数据访问策略）、P2（Eval 端口适配器与补丁审批账本）已在 `data-agent` 内完成，但尚未被 `agent-platform` 与 `agentos-platform` 消费。用户选择「零代码配置接入」作为跨仓首选路径，并接受 `agentos-platform` 装配层的最小 Bean 改动以打通真实审批链。

关键约束：
- `agent-platform` 与 `agentos-platform` 独立发版，不引入跨仓 Maven 编译依赖；
- 两个平台的核心引擎（`agent-platform-core`、`ActionEngine`、`ActionValidationChain`）不改；
- 未鉴权、远端不可用必须与「判定 0 分 / 审批拒绝」明确区分，不得静默降级；
- 规则补丁审批与高风险动作审批需共用同一幂等账本语义。

## 决策

| 决策点 | 选项 | 选定 | 理由 | 不选其他选项的原因 |
|---|---|---|---|---|
| 跨仓协议 | SPI 强类型 / HTTP JSON / MCP Tool | **HTTP JSON** | 复用 `agent-platform` 既有 `HttpEvalJudgeAdapter` 与 `FileEvalDatasetAdapter` 协议；零新增端口实现 | 跨仓 Maven 依赖耦合发版；MCP 需新增工具服务端与客户端配置 |
| `agent-platform` 改动 | 新增端口实现 / 仅配置 | **仅配置** | `eval.judge.http` 指向 `/api/platform/judge`，`eval.dataset.file` 消费导出的 JSONL | 新增实现需改 `PortImplementationCatalog` 与契约测试清单 |
| `agentos-platform` 改动 | 改 `ActionValidationChain` / 替换审批 Bean | **替换装配 Bean** | `BridgeConfiguration` 新增 `ApprovalWorkflow` Bean；配置为空时用原内存实现 | 改核心校验链或动作引擎会扩大影响面并破坏向后兼容 |
| 审批语义 | 共用 P2 `ApprovalLedger` | **共用** | 幂等键 `tenant:outcomeId:category`，状态 `PENDING/APPROVED/REJECTED/REVOKED`，只有 `APPROVED` 生效 | 两套账本会导致「平台已批准但规则不生效」的分叉 |

## 实现

### data-agent（HTTP 边界）

- `web/PlatformBridgeHandler`：`/api/platform/judge`（对齐 `HttpEvalJudgeAdapter` 的 `POST /judge`）、`/api/platform/eval-dataset`（导出 JSONL）、`/api/platform/policy-check`、`/api/platform/semantic-contracts`、`/api/platform/approvals`、`/api/platform/approvals/decision`。
- `web/AnalysisServer`：注册 `/api/platform/` 上下文；新增共享 `ApprovalLedger` 与 `DataAccessPolicy` 构造重载；当租户已启用统一账本时，`/api/patches` 返回 409，避免两套审批结论互相覆盖。
- `feedback/approval/ApprovalLedger`：补充 `reject(PatchIdempotencyKey, String)`，使 `PENDING → REJECTED` 可追溯且不进入生效集合。

### agentos-platform（最小装配层）

- `app/config/RemoteApprovalWorkflow`：继承 `ApprovalWorkflow`，把 `create/approve/reject/isApproved` 同步到 `data-agent` 的 `/api/platform/approvals*`；远端不可用抛 `IllegalStateException`，绝不放行。
- `app/config/BridgeConfiguration`：`actionEngine(ApprovalWorkflow)` 注入审批 Bean；`approvalWorkflow(...)` 按 `agentos.approvals.remote.base-uri` 选择远程账本或原内存实现。
- `app/src/main/resources/application.yml`：新增 `agentos.approvals.remote.*` 环境变量绑定（默认空，保持现有行为）。

### agent-platform（零代码）

无需改动 Java 源码。部署侧配置：

```yaml
agent-platform:
  ports:
    eval-judge:
      implementation: eval.judge.http
      options:
        eval.judge.http:
          base-uri: https://data-agent.internal/api/platform
    eval-dataset:
      implementation: eval.dataset.file
      options:
        eval.dataset.file:
          directory: /var/lib/agent-platform/eval-datasets
```

把 `GET /api/platform/eval-dataset` 的响应保存为 `/var/lib/agent-platform/eval-datasets/v1.jsonl`。

## 变更影响

- 影响的已有类：`AnalysisServer`（新增构造重载与平台路由）、`ApprovalLedger`（新增 `reject`）、`BridgeConfiguration`（`actionEngine` 改为注入 `ApprovalWorkflow` Bean）。
- 向后兼容：所有旧构造重载保留；`agentos.approvals.remote.base-uri` 默认为空时仍使用 `new ApprovalWorkflow()`；`agent-platform` 源码零改动。
- 调用方需配合：使用统一审批账本的租户改用 `/api/platform/approvals/decision`；`agentos-platform` 部署时按需设置环境变量。
- 旧代码共存：旧 `/api/patches` 在未被统一账本接管的租户上继续可用；`ActionValidationChain`、`ActionEngine` 未被修改。

## 补偿、幂等与失败策略

| 分支 | 回滚/补偿逻辑位置 | 幂等保证 | 失败策略 |
|---|---|---|---|
| P0 语义契约 | `SemanticContractRegistry.registerMetric`（冲突拒绝）、`applyAuthoritativeMetric`（显式升级） | 按 `tenant + metricName` 唯一登记 | 口径冲突返回 400，禁止静默覆盖 |
| P1 AST 门禁 | `AstDataAccessPolicy.check` | 纯函数判定，无副作用 | 违规返回 `PolicyDecision.deny`，HTTP 层返回 `allowed=false` |
| P2 审批账本 | `ApprovalLedger.approve/reject/revoke` | `PatchIdempotencyKey(tenant, outcomeId, category)` | 重复批准/拒绝/撤销返回 409；远端不可用 fail-closed |
| AgentOS 动作审批 | `RemoteApprovalWorkflow.create/approve/reject/isApproved` | 远端幂等键 `tenant:actionId:category` | HTTP 非 2xx 或网络异常抛 `IllegalStateException`，不执行动作 |

## 验证

- `data-agent`：221 tests，0 failures，0 errors（含 `PlatformBridgeHttpTest` 5 项、`ApprovalLedgerTest.reject*`）。
- `agentos-platform`：`RemoteApprovalWorkflowTest` + `BridgeConfigurationApprovalTest` + `MigrationsInSyncTest` 共 7 tests，0 failures，0 errors。
- `agent-platform`：`agent-platform-adapter` Eval 契约测试通过；`agent-platform-core` 全量测试存在 1 项与本次改动无关的既有失败（`ContractVerificationCatalogTest`：清单声明但未登记 `knowledge.retriever.pgvector`、`execution.unit.postgres`）。
- `agentos-platform` 全量 `mvn test` 中 48 项 E2E/JDBC 测试因本机 PostgreSQL `localhost:55432` 未启动而报错，与本次改动无关。

## 约束自检

- A1 搜索复用：复用 `HttpEvalJudgeAdapter`、`FileEvalDatasetAdapter`、`ApprovalWorkflow`、`AstDataAccessPolicy`、`ApprovalLedger`，未新建平行接口。
- A2 分层依赖：`PlatformBridgeHandler` 位于 `web` 层，仅依赖 `service/policy/feedback`；`RemoteApprovalWorkflow` 位于 `app.config` 装配层。
- A3 扩展策略：通过 Spring Bean 与端口配置切换实现，无 `if (type == X)` 业务分支。
- A4 事务参与者分离：审批适配与核心动作引擎分离，策略判定与在线分析分离。
- A5 变更影响：已输出。
- A6 单元测试骨架：新增 `PlatformBridgeHttpTest`、`RemoteApprovalWorkflowTest`、`BridgeConfigurationApprovalTest` 及 `ApprovalLedgerTest.reject*`，均含 happy path 与失败路径。
- B1–B5：命名/常量/日期/集合/异常/方法长度符合约束；公共方法均有 Javadoc。
- C1–C8：本次不涉及 Seata 分布式事务；失败补偿、幂等与重试策略见上表。
