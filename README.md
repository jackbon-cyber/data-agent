# data-agent

一个可信数据分析 Agent 的骨架：**本体做约束、代码做门禁、独立上下文做盲审、评测做回流**。

核心主张不是「模型能一次做对」，而是**做错了能被发现**。

## 为什么这样设计

直接让模型出分析报告，有四类具体失败：

| 失败 | 例子 | 谁来发现 |
|---|---|---|
| 口径错 | 把曝光 PV 当点击 UV | 语义底座 + 门禁 |
| 查空硬编 | SQL 失败或零行，仍写出结论 | 门禁 |
| 逻辑漏 | 只看大盘不下钻 | 评测（轨迹） |
| 自我确认 | 自己写、自己查、自己说没问题 | 盲审 |

## 分层

```text
semantic  ←  generate  ←  gate  ←  verify  ←  feedback
```

| 层 | 职责 | 关键约束 |
|---|---|---|
| `semantic` | 对象、关系、指标口径 | 关系必须声明粒度与基数，缺失即拒绝 |
| `generate` | 意图 → SQL → 执行 → 草稿 | 没有数据就没有结论；未知指标报错而不降级 |
| `gate` | 纯代码检查 | 基于 AST 而非正则；不调用任何模型 |
| `verify` | 盲审 | 输入类型只有四个字段，草稿传不进去 |
| `feedback` | 错题集与规则补充 | 未批准的规则不生效 |

## 快速开始

需要 JDK 21。本机 `JAVA_HOME` 指向 21，但终端 PATH 里可能先是 17，构建前请确认：

```powershell
$env:JAVA_HOME = "F:\tools\jdk21\jdk-21.0.13+9"
$env:PATH = "$env:JAVA_HOME\bin;$env:PATH"
```

运行全部测试：

```powershell
mvn test
```

启动工作台（前端 + API）：

```powershell
mvn dependency:build-classpath -Dmdep.outputFile=cp.txt
java -cp "target/classes;$(Get-Content cp.txt)" com.example.dataagent.web.AnalysisServer
```

打开 <http://localhost:8080>。

## 接口

`POST /api/analyze`

```json
{
  "question": "有效点击率为什么下降",
  "metric": "有效点击率",
  "dimension": "category",
  "table": "search_event",
  "filters": []
}
```

返回 SQL、结果、门禁结论、复核判定与 `trusted`（仅当门禁与复核都放行时为 `true`）。

未知指标返回 `400` 并说明原因，不会退化成 `select *`。

## 前端

`src/main/resources/static/`：提问表单、判定「检验章」、结果条形图、SQL 与数据表。
无外部依赖，离线可用；支持键盘焦点与 `prefers-reduced-motion`。

## 文档

- `docs/evaluation-report.md`：可行性评估
- `docs/verification-report.md`：验证记录
- `docs/adr/`：架构决策
- `GLOSSARY.md`：术语

规格与变更记录见 OpenSpec 仓库中的 `changes/add-trustworthy-data-agent`。
