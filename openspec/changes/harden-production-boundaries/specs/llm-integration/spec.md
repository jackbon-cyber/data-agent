# Spec Delta

## ADDED Requirements

### Requirement: 意图解析的模型调用必须有过本体验证的契约

当意图由模型解析时，模型输出 MUST 先被解析为意图结构，MUST 再逐项过本体校验，之后才能进入 SQL 生成。MUST NOT 把模型输出直接当作表名或列名使用。

模型不可用或校验失败时 MUST 回退到显式参数，并在响应中标注意图来源。

#### Scenario: 模型编造列名被拦下

- **WHEN** 模型解析出的维度不在这张表的列里
- **THEN** 意图被拒绝并指出该列
- **AND** 若请求带有显式维度则使用显式维度

#### Scenario: 模型超时不影响显式参数

- **WHEN** 模型调用超时且请求带有显式指标
- **THEN** 使用显式指标继续
- **AND** 响应标注意图来源为显式参数

### Requirement: 意图解析的提示不得包含可执行 SQL

意图解析的提示 MUST NOT 包含任何可执行 SQL，MUST NOT 让解析步骤拥有执行能力。解析器 MUST 只返回意图结构。

#### Scenario: 解析器不产出 SQL

- **WHEN** 意图解析完成
- **THEN** 输出中不含 SQL 文本
