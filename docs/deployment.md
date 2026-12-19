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
| `FEEDBACK_DB` | 否 | 错题与规则的落盘目录 |
| `QUERY_TIMEOUT_SECONDS` | 否 | 单条查询超时秒数，默认 30 |
| `QUERY_MAX_ROWS` | 否 | 单条查询最大行数，默认 1000；超过即被门禁判失败 |
| `RATE_LIMIT_PER_MINUTE` | 否 | 每租户每分钟请求上限，默认 60 |
| `AUDIT_LOG_DIR` | 否 | 审计日志目录，默认 `target/audit`，按天写成 `.jsonl` |
| `TLS_KEYSTORE` | 生产必需 | PKCS12 证书路径 |
| `TLS_KEYSTORE_PASSWORD` | 生产必需 | 证书口令 |

**没有任何令牌配置时进程拒绝启动**，这是有意为之。

每个响应都带 `X-Request-Id` 头，审计日志里可用它串联一次请求。超限时返回 `429` 并带 `Retry-After`。

## 五、生产检查清单

- [ ] 配置 `API_TOKENS`（多租户）而非单一共享令牌
- [ ] 启用 TLS（`TLS_KEYSTORE`），或由反向代理终结 TLS 并禁止直连明文端口
- [ ] 使用 PostgreSQL / MySQL，不用 H2
- [ ] 数据库账号最小权限，**必须是只读账号**：应用侧的连接只读是纵深防御，部分驱动（实测 H2）会忽略它，真正的写入防线是语句白名单
- [ ] 密码来自密钥管理而非明文环境
- [ ] 模型密钥不进入镜像层与日志
- [ ] 按业务量调整 `RATE_LIMIT_PER_MINUTE`（应用内已限流，网关层可再限一层）
- [ ] 审计日志目录 `AUDIT_LOG_DIR` 挂到持久盘，并配置轮转与留存（应用内已写审计，不负责轮转）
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

目前没有专门的健康检查端点。可用 `GET /api/ontology` 作为存活探针：它不需要鉴权，返回 200 且带指标列表即表示服务可用。

## 八、已知的生产缺口

- 无速率限制、无审计日志。
- 无健康检查端点与指标暴露。
- 连接池上限写死在代码里，不可配置。
- 单实例内存态限流，无法多实例共享。
