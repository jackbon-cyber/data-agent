# llm-integration Specification

## Purpose
约定模型如何被接入这个系统：通过可替换的统一客户端调用，密钥只来自环境变量而不进代码库，模型返回的一切内容都被当作不可信输入，先清理再交给门禁，失败时显式报错而不是静默降级。

## Requirements

### Requirement: 模型接入必须可替换且不留后门

生成与复核 SHALL 通过统一的客户端接口调用模型，MUST NOT 在业务代码里直接拼 HTTP 请求。

密钥 MUST 只来自环境变量或密钥管理，MUST NOT 出现在代码、配置样例或日志中。

#### Scenario: 没有密钥时降级而不是崩溃

- **WHEN** 未配置模型密钥
- **THEN** 系统使用确定性的模板实现
- **AND** 启动时明确说明当前用的是哪一种

#### Scenario: 密钥不进代码库

- **WHEN** 检索仓库内容
- **THEN** 找不到任何真实密钥
- **AND** 配置说明只提及环境变量名

### Requirement: 模型输出必须被当作不可信输入

模型返回的 SQL SHALL 先剥去代码围栏并经过门禁，MUST NOT 直接执行。

因为模型会返回带 Markdown 围栏、多余说明甚至危险语句的文本。

#### Scenario: 带围栏的 SQL 被清理

- **WHEN** 模型返回 ```sql 包裹的语句
- **THEN** 取出其中的 SQL 再执行

#### Scenario: 模型给出的 SQL 仍要过门禁

- **WHEN** 模型生成的 SQL 缺少强制过滤
- **THEN** 门禁照样拦下，不因来自模型而放行

### Requirement: 模型失败必须显式

调用失败或超时 SHALL 抛出明确的异常，MUST NOT 静默返回空结果或假装成功。

#### Scenario: 网络错误不被吞掉

- **WHEN** 模型端点不可达
- **THEN** 抛出可识别的异常并保留原因
