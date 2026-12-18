# 端到端与联调验证

记录「测到了什么」与「怎么证明测试本身有效」。

## 一、层次

| 层次 | 测试 | 覆盖 |
|---|---|---|
| 单元 | 各 `*Test` | 语义底座、AST 门禁、复核比较、轨迹、鉴权、租户隔离、存储 |
| 服务层端到端 | `EndToEndTest` | 提问 → 生成 → 门禁 → 盲审 → 可信报告 |
| 评测回流端到端 | `EvaluationFeedbackEndToEndTest` | 评测 → 错题落盘 → 规则补充 → 审批后生效 |
| HTTP 层联调 | `HttpApiTest` | 真实端口上的路由、鉴权、序列化、静态资源 |
| 真实数据库 | `PostgresIntegrationTest` | PostgreSQL 16 上的建表与读写（需 `TEST_PG_URL`） |
| 压力 | `LoadTest` | 并发 32 / 128 下的延迟与吞吐 |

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

`mvn clean test`：117 条通过，0 失败。

## 六、仍未覆盖

- 没有浏览器级测试（前端由 HTTP 层测试 + 手工验证覆盖）。
- 没有对真实模型输出稳定性的回归（模型输出有随机性）。
- 未做多实例部署下的联调。
