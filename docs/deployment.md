# 部署说明

## 一、产物

本项目产出可执行 class 与依赖，不带内置 Web 容器配置。部署方式有两种：直接以 `java` 启动主类，或打成一个 fat jar。

主启动类：`com.example.dataagent.web.AnalysisServer`

## 二、构建

```powershell
$env:JAVA_HOME = "F:\tools\jdk21\jdk-21.0.13+9"
$env:PATH = "$env:JAVA_HOME\bin;$env:PATH"
mvn clean package
mvn dependency:build-classpath -Dmdep.outputFile=cp.txt
```

## 三、运行

```powershell
java -cp "target/classes;$(Get-Content cp.txt)" com.example.dataagent.web.AnalysisServer
```

Linux / macOS 用 `:` 作 classpath 分隔符。

## 四、配置项

全部通过**环境变量**提供，没有配置文件。

| 变量 | 必需 | 说明 |
|---|---|---|
| `API_TOKENS` | 二选一 | 多租户，格式 `租户:令牌,租户:令牌` |
| `API_TOKEN` | 二选一 | 单租户（未设 `API_TOKENS` 时使用） |
| `LLM_BASE_URL` | 否 | OpenAI 兼容端点；不设则用离线实现 |
| `LLM_API_KEY` | 否 | 模型密钥 |
| `LLM_MODEL` | 否 | 模型名 |
| `DB_KIND` | 否 | `H2`（默认）/ `POSTGRESQL` / `MYSQL` |
| `DB_URL` / `DB_USER` / `DB_PASSWORD` | 否 | 数据库连接 |
| `FEEDBACK_DB` | 否 | 错题、规则补充与审批账本（`approval_record` 表）的落盘目录；审批记录跨重启恢复 |
| `QUERY_TIMEOUT_SECONDS` | 否 | 单条查询超时秒数，默认 30 |
| `QUERY_MAX_ROWS` | 否 | 单条查询最大行数，默认 1000；超过即被门禁判失败 |
| `RATE_LIMIT_PER_MINUTE` | 否 | 每租户每分钟请求上限，默认 60 |
| `RATE_LIMIT_BACKEND` | 否 | `memory`（默认，单实例）/ `redis`（多实例共享额度） |
| `REDIS_URL` | 选了 `redis` 时必需 | 共享限流存储，如 `redis://:密码@主机:6379` |
| `REDIS_TIMEOUT_MILLIS` | 否 | 共享限流存储的连接与读写超时，默认 200 |
| `AUDIT_LOG_DIR` | 否 | 审计日志目录，默认 `target/audit`，按天写成 `.jsonl` |
| `AUDIT_LOG_RETENTION_DAYS` | 否 | 审计日志留存天数，默认 30；超过的按天文件会被清理 |
| `TRACING_SAMPLE_RATE` | 否 | 追踪采样率 `0..1`，默认 1；为 0 时仍传播 trace ID 但不记录 span |
| `DB_POOL_SIZE` | 否 | 数据库连接池上限，默认 10 |
| `MAX_REQUEST_BYTES` | 否 | 请求体最大字节数，默认 1048576（1 MiB）；超限返回 `413` |
| `SHUTDOWN_GRACE_SECONDS` | 否 | 停机时等待在途请求的秒数，默认 20 |
| `TLS_KEYSTORE` | 生产必需 | PKCS12 证书路径 |
| `TLS_KEYSTORE_PASSWORD` | 生产必需 | 证书口令 |

**没有任何令牌配置时进程拒绝启动**，这是有意为之。
**任一数值型变量为零、负数或非数字时进程拒绝启动**，并报出变量名：静默退回默认值会让人以为配置已生效。

每个响应都带 `X-Request-Id` 头，审计日志里可用它串联一次请求。若请求带合法的 W3C `traceparent`，响应会回写同一个 trace ID；非法头会被忽略并重新生成，不会因此拒绝请求。超限时返回 `429` 并带 `Retry-After`。
请求体过大返回 `413`，未预期错误返回 `500`（含 `requestId`，不含堆栈），两者都会写审计。

### 探针与指标

| 端点 | 用途 | 鉴权 |
|---|---|---|
| `/healthz` | 存活探针：只表示进程能处理请求，不检查任何依赖 | 不需要 |
| `/ready` | 就绪探针：检查数据库与本体，不可用时返回 `503` 并逐项说明 | 不需要 |
| `/metrics` | Prometheus 文本格式指标 | 不需要 |

**探针不要再指向 `/api/ontology`**：它需要鉴权且依赖本体加载，本体损坏会导致容器被误判为死亡并反复重启。
建议：`livenessProbe` → `/healthz`，`readinessProbe` → `/ready`。

### 多实例部署

默认的 `memory` 限流后端在每个实例内各记一份计数，多实例部署时**实际额度 = 配置值 × 实例数**。
需要真正的全局额度时，配置 `RATE_LIMIT_BACKEND=redis` 与 `REDIS_URL`，所有实例共享同一份计数。
共享存储不可用时请求会被放行（fail-open）而不会被拒绝，同时 `dataagent_ratelimit_store_errors_total` 会增加：
限流是保护措施而不是鉴权，不应让缓存故障升级为整站不可用。

## 五、生产检查清单

- [ ] 配置 `API_TOKENS`（多租户）而非单一共享令牌
- [ ] 启用 TLS（`TLS_KEYSTORE`），或由反向代理终结 TLS 并禁止直连明文端口
- [ ] 使用 PostgreSQL / MySQL，不用 H2
- [ ] 数据库账号最小权限，**必须是只读账号**：应用侧的连接只读是纵深防御，部分驱动（实测 H2）会忽略它，真正的写入防线是语句白名单
- [ ] 密码来自密钥管理而非明文环境
- [ ] 模型密钥不进入镜像层与日志
- [ ] 按业务量调整 `RATE_LIMIT_PER_MINUTE`（应用内已限流，网关层可再限一层）
- [ ] 多实例部署时配置 `RATE_LIMIT_BACKEND=redis` 与 `REDIS_URL`，否则额度按实例数翻倍
- [ ] 探针指向 `/healthz`（存活）与 `/ready`（就绪），不要指向业务接口
- [ ] 审计日志目录 `AUDIT_LOG_DIR` 挂到持久盘；应用内按天切分并按 `AUDIT_LOG_RETENTION_DAYS` 清理，合规要求更长保留期时需调大或另做归档
- [ ] 以非 root 用户运行

## 六、容器化示例

代码仓库目前不含 Dockerfile。最小可用写法如下：

```dockerfile
FROM eclipse-temurin:21-jdk AS build
WORKDIR /app
COPY . .
RUN mvn -q -DskipTests dependency:copy-dependencies -DoutputDirectory=target/dependency \
 && mvn -q -DskipTests package

FROM eclipse-temurin:21-jre
WORKDIR /app
COPY --from=build /app/target/classes ./classes
COPY --from=build /app/target/dependency ./dependency
USER 1000
EXPOSE 8080
ENTRYPOINT ["java", "-cp", "classes:dependency/*", "com.example.dataagent.web.AnalysisServer"]
```

仓库当前不含 `mvnw`，镜像内需自带 Maven（上面的 build 阶段使用官方镜像中的 `mvn`）。

## 七、健康检查

目前没有专门的健康检查端点。可用 `GET /api/ontology` 作为存活探针：带上 `Authorization: Bearer <令牌>` 返回 200 且带该租户的指标列表，即表示服务与元数据都可用。

## 八、停机

进程收到 `SIGTERM` 时会执行优雅停机：先停止接收新请求，再在 `SHUTDOWN_GRACE_SECONDS` 内等待在途请求写完响应，最后强制关闭线程池。容器编排的 `terminationGracePeriodSeconds` 必须大于该值，否则宽限期还没走完就被 `SIGKILL`。

## 九、已知的生产缺口

- 无健康检查端点与指标暴露。
- 单实例内存态限流，无法多实例共享。
- 无日志轮转（审计文件由外部 logrotate 负责）。
- 无 OpenTelemetry 之类的分布式追踪，只有请求 ID 与审计日志。
- L3 评测集与线上失败回流仍需人工介入。
