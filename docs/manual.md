# 操作手册

面向使用者与运维。安装与架构见 `README.md`。

## 一、启动

### 1. 前置

- JDK 21
- Maven 3.9+

```powershell
$env:JAVA_HOME = "F:\tools\jdk21\jdk-21.0.13+9"
$env:PATH = "$env:JAVA_HOME\bin;$env:PATH"
```

### 2. 启动类

主启动类是 `com.example.dataagent.web.AnalysisServer`，入口方法 `main`。

它启动一个 JDK 自带 HTTP 服务，同时提供 API 与前端页面，默认端口 8080。

### 3. 最小启动（本地开发）

```powershell
$env:API_TOKEN = "dev-token"
mvn dependency:build-classpath -Dmdep.outputFile=cp.txt
java -cp "target/classes;$(Get-Content cp.txt)" com.example.dataagent.web.AnalysisServer
```

浏览器打开 <http://localhost:8080>。

未配置模型密钥时会自动使用离线实现（模板生成 + 重跑比对），所有功能仍可用。

### 4. 接入真实模型

```powershell
$env:LLM_BASE_URL = "https://.../compatible-mode/v1"
$env:LLM_API_KEY = "sk-..."
$env:LLM_MODEL   = "qwen3.6-plus"
```

密钥**只从环境变量读取**，不会写进代码或日志。启动日志会打印当前使用的模型名。

## 二、使用

### 1. 提问

在首页表单里填：

| 字段 | 必填 | 说明 |
|---|---|---|
| 问题 | 是 | 自然语言提问 |
| 指标 | 否 | 指标名；填了才会套用该指标的口径与强制过滤 |
| 表 | 由前端自动带出 | 主表 |
| 维度 | 否 | 需要下钻时填 |
| 过滤 | 否 | 额外过滤条件 |

### 2. 读懂结果

每次分析返回五块内容：

- **SQL**：实际执行的语句。
- **结果**：返回的数据与行数。
- **门禁**：通过 / 失败及原因（失败一定给出具体原因）。
- **复核判定**：`PASSED` / `PARTIAL` / `FAILED`，附差异说明与建议下一步。
- **轨迹**：这次执行走过的步骤。

`trusted` 为 `true` 只有当门禁与复核都放行。**不是 `true` 就不能当作可信报告使用。**

### 3. 常见状态码

| 状态 | 含义 | 处理 |
|---|---|---|
| 200 | 正常 | - |
| 400 | 请求有误（例如未知指标、非法 JSON、租户缺失） | 看 `error` 字段，修正指标名或请求体 |
| 401 | 未授权 | 检查 `Authorization: Bearer <令牌>` |
| 405 | 方法不对 | 分析接口只接受 POST |
| 413 | 请求体过大 | 减小请求体，上限见 `MAX_REQUEST_BYTES` |
| 429 | 超出限流 | 按 `Retry-After` 稍后重试，额度见 `RATE_LIMIT_PER_MINUTE` |
| 500 | 服务内部错误 | 用响应里的 `requestId` 去审计日志定位；错误细节只留在服务端 |
| 503 | 就绪探针发现依赖不可用 | 只在 `/ready` 出现：检查响应里的 `checks` 看是数据库还是本体 |

排查顺序建议：先看 `/healthz`（进程是否活着），再看 `/ready`（依赖是否可用），
然后看 `/metrics`（哪个状态码在涨），最后用 `requestId` 或 trace ID 去审计日志里找具体请求。

## 三、规则审批

分析失败会回流成错题，并生成**待审批**的规则补充。规则在批准前不生效。

- 前端：页面的规则审批区列出待批规则，可批准或拒绝。
- API：`GET /api/patches` 查看，`POST /api/patches` 带 `{"id":1,"action":"approve"}` 或 `"reject"`。

已批准的规则不能被悄悄删掉；只能拒绝尚未批准的规则。

## 四、多租户与鉴权

两种配置方式：

```powershell
# 多租户
$env:API_TOKENS = "acme:token-a,globex:token-b"
# 或单租户
$env:API_TOKEN = "dev-token"
```

- 没有配置任何令牌时**拒绝启动**，不会以放行模式运行。
- 各租户的错题与规则互相不可见，也不能审批对方租户的规则。
- 令牌使用恒定时间比较，前缀不会被误判为命中。

## 五、HTTPS

生产必须启用 TLS，否则令牌与查询结果都是明文传输。

```powershell
$env:TLS_KEYSTORE = "config/tls/server.p12"
$env:TLS_KEYSTORE_PASSWORD = "..."
```

生成自签证书（仅测试）：

```powershell
& "$env:JAVA_HOME\bin\keytool.exe" -genkeypair -alias dataagent -keyalg RSA -keysize 2048 `
  -validity 365 -dname "CN=localhost" -ext "SAN=dns:localhost,ip:127.0.0.1" `
  -storetype PKCS12 -keystore server.p12 -storepass changeit -keypass changeit
```

启用后同一端口的明文 HTTP 请求不会被处理。证书缺失或口令错误会**启动失败**，不会静默退回明文。

## 六、数据库

默认 H2（演示与测试）。生产使用 PostgreSQL 或 MySQL：

```powershell
$env:DB_KIND = "POSTGRESQL"
$env:DB_URL = "jdbc:postgresql://localhost:5432/data_agent"
$env:DB_USER = "postgres"
$env:DB_PASSWORD = "..."
```

连接通过 HikariCP 连接池管理。连接池上限目前由代码按数据库类型固定（H2 为 10，PostgreSQL/MySQL 为 20），尚不支持通过环境变量调整。

## 七、评测与回归

```powershell
# 跑基线评测
java -cp "target/classes;$(Get-Content cp.txt)" com.example.dataagent.eval.BaselineRunner
```

报告写入 `target/eval/baseline.json`。与基线比较后若出现回退，进程以退出码 1 结束，可直接用于 CI 阻断。

## 八、压测

```powershell
java -cp "target/classes;$(Get-Content cp.txt)" com.example.dataagent.load.LoadTest
```

## 九、测试

```powershell
mvn test            # 全量（H2 内存库，无需外部依赖）
mvn clean test      # 改了源码后建议强制重编，避免增量编译的陈旧 class
```

真实 PostgreSQL 集成测试与真实后端端到端需要：

```powershell
$env:TEST_PG_URL = "jdbc:postgresql://localhost:55432/data_agent"
$env:TEST_PG_USER = "postgres"
$env:TEST_PG_PASSWORD = "postgres"
mvn test            # RealBackendE2ETest 与 PostgresIntegrationTest 会真实执行
```

前端浏览器联调（Playwright，复用系统 Chrome），需先启动后端：

```powershell
cd ui-tests
npm install
node node_modules\@playwright\test\cli.js test
```

## 十、故障排查

| 现象 | 原因 | 处理 |
|---|---|---|
| 启动即退出，提示没有令牌 | 未配置 `API_TOKEN( S )` | 配置令牌 |
| 启动即退出，提示某个变量必须是整数 | 该环境变量为空以外的非法值 | 按消息里的变量名修正 |
| 401 | 令牌错误或缺少 Bearer 前缀 | 检查请求头 |
| 400 未知指标 | 指标名不在该租户的语义底座里 | `GET /api/ontology`（带令牌）查看该租户可用指标 |
| 413 | 请求体超过 `MAX_REQUEST_BYTES` | 减小请求体或调大上限 |
| 500 | 服务内部错误 | 拿响应里的 `requestId` 去 `AUDIT_LOG_DIR` 里检索，服务端日志有堆栈 |
| 停机时请求被截断 | `SHUTDOWN_GRACE_SECONDS` 小于在途请求耗时 | 调大宽限期，并让编排的 `terminationGracePeriodSeconds` 大于它 |
| 启动失败，提示装载 TLS 失败 | 证书路径或口令错误 | 核对 `TLS_KEYSTORE` 与口令 |
| 测试结果可疑地「全过」 | 增量编译用了旧 class | `mvn clean test` |
