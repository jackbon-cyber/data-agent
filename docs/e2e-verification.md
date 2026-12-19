# 端到端与联调验证

记录「测到了什么」与「怎么证明测试本身有效」。

## 一、层次

| 层次 | 测试 | 覆盖 |
|---|---|---|
| 单元 | 各 `*Test` | 语义底座、AST 门禁、复核比较、轨迹、鉴权、租户隔离、存储 |
| 服务层端到端 | `EndToEndTest` | 提问 → 生成 → 门禁 → 盲审 → 可信报告（同进程、H2） |
| 评测回流端到端 | `EvaluationFeedbackEndToEndTest` | 评测 → 错题落盘 → 规则补充 → 审批后生效 |
| HTTP 层联调 | `HttpApiTest` | 真实端口上的路由、鉴权、序列化、静态资源（H2、离线模型） |
| **真实后端端到端** | `RealBackendE2ETest` | **真实 PostgreSQL + 真实 HTTP 端口**，需 `TEST_PG_URL` |
| **前端浏览器联调** | `ui-tests`（Playwright） | **真实 Chrome + 真实后端**，见下节 |
| 真实数据库 | `PostgresIntegrationTest` | PostgreSQL 16 上的建表与读写（需 `TEST_PG_URL`） |
| 压力 | `LoadTest` | 并发 32 / 128 下的延迟与吞吐 |

## 一之二、真实后端端到端做了什么

`RealBackendE2ETest` 不是同进程调类：它用 `DataSources.pooled` 连真实 PostgreSQL，
再启动真的 `AnalysisServer` 监听端口，用 `HttpClient` 发真实请求。

- 先断言 `DatabaseMetaData` 返回的确实是 PostgreSQL：**连错库时后面的断言毫无意义**。
- 搜索场景与制造场景各跑一条分析，断言返回非空数据、有复核判定、有轨迹。
- 规则审批：写入 → 经 HTTP 批准 → 再经 HTTP 读到，验证跨请求的持久化。

运行方式：

```powershell
$env:TEST_PG_URL = "jdbc:postgresql://localhost:55432/data_agent"
$env:TEST_PG_USER = "postgres"
$env:TEST_PG_PASSWORD = "postgres"
mvn test -Dtest=RealBackendE2ETest
```

没有 `TEST_PG_URL` 时整类跳过，而不是假装通过。

## 一之三、前端真实联调（浏览器实测）

用真实浏览器打开 `http://localhost:8080/` 操作，而不是只看静态文件是否存在：

| 检查 | 结果 |
|---|---|
| 页面加载、表单与下拉项渲染 | 通过 |
| 指标下拉包含语义底座里的指标 | 通过 |
| 未填令牌时明确提示「未授权」 | 通过 |
| 填令牌后完成分析并渲染 SQL、图表、口径 | 通过 |
| 图表真的画出条形（子元素数 > 3） | 通过 |
| 复核判定与原因展示给用户 | 通过 |
| 请求 ID 与意图来源展示（排查线索） | 通过 |

共 7 条，已自动化。

运行方式（需先启动后端：`API_TOKEN=ui-token` 监听 8080）：

```powershell
cd ui-tests
npm install
node node_modules\@playwright\test\cli.js test
```

复用系统已安装的 Chrome（`channel: 'chrome'`），不下载浏览器二进制。

**反证**：故意把一条断言改成必然不成立后重跑，确认 1 条失败；恢复后全绿。
说明这些断言真的在检查页面内容。

### 接真实模型时暴露的问题

用真实模型（`qwen3.6-plus`）重跑时最初有 2 条失败。排查后确认**不是产品缺陷**：
真实模型单次响应约 60 秒（离线实现只要几十毫秒），而这两条测试的第一句断言没有显式超时，
用的是 Playwright 默认的 5 秒。

修正为统一的 120 秒显式超时后，真实模型下全部通过。

后来又暴露一次同类问题：`playwright.config.js` 的整条用例超时是 90 秒，比断言里的 120 秒还短，
「填令牌后能完成一次分析并渲染结果」被用例超时掐断（单跑 1.2 分钟通过）。
把用例超时提到 240 秒后解决。

教训：**与外部模型交互的断言必须显式设置超时，而且用例超时必须大于断言超时**，
默认值是按毫秒级操作设计的。

踩到的坑：测试目录不能放在 `testDir: '../specs'` 这样的上级目录，Playwright 1.49 会挂起不返回；
改为项目内 `tests/` 即可。

## 二、HTTP 层联调做了什么

`HttpApiTest` 真的启动 `AnalysisServer`（随机空闲端口），并用 JDK `HttpClient` 发真实请求，覆盖：

- 首页与静态资源（`/`、`/app.js`、`/app.css`），含 Content-Type。
- 目录穿越 `/../pom.xml` 被挡下（404）。
- `/api/ontology` 返回指标列表。
- `/api/analyze`：无令牌 401、错令牌 401、GET 405、正常请求 200 且响应含 `sql`、`verdict`、`trajectory`。
- 未知指标返回 400 而非 500。
- `/api/patches`：未鉴权 401、空列表、审批不存在的规则被拒 400。
- 未知路径 404。

共 13 条。

## 三、怎么证明测试不是摆设（反证）

全部通过也可能是测试太松，所以做了变异检查：把 `AnalysisServer` 里的鉴权临时改成「恒为通过」，重跑 `HttpApiTest`。

结果：3 条鉴权测试立即失败（`analyzeIsRejectedWithoutToken`、`analyzeIsRejectedWithWrongToken`、`patchesRequireAuthentication`）。说明它们真的在检查鉴权。之后已恢复源码。

同一思路也用在评测集上：`EvaluationDiscriminationTest` 喂给一个会漏掉强制过滤的生成器，断言通过率必须下降。

## 四、踩到的一个坑（值得记住）

变异检查后我用 `Move-Item` 恢复源码，文件时间戳回到旧值，比被变异编译出的 `.class` 还**旧**，Maven 增量编译因此跳过重编，全量测试实际跑的是有缺陷的旧 class，表现为 3 条鉴权测试莫名失败。

判断方法：比较源码与 `.class` 的修改时间。处置：`mvn clean test`。

**结论：改动源码后若结果反常，先做干净重编。**

## 五、结果

后端（`mvn clean test`，连真实 PostgreSQL 16）：184 条通过，0 跳过，0 失败。

前端浏览器联调：

| 后端模型 | 结果 |
|---|---|
| 离线实现 | 6 条通过 |
| 真实模型 `qwen3.6-plus` | 7 条通过（首轮 6 条，超时配置修正后补跑第 7 条） |

模型连通性单独验证过：经项目自己的 `ChatClient` 调用，约 4.2 秒返回。

## 六、仍未覆盖

- 前端浏览器测试目前只覆盖主流程（7 条），未覆盖错误分支与移动端布局。
- 没有对真实模型输出稳定性的回归（模型输出有随机性，同一问题两次可能不同）。
- 未做多实例部署下的联调。
