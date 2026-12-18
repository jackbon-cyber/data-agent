# 可信数据分析 Agent 实现计划

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** 在独立仓库 `data-agent` 中实现「本体做约束、代码做门禁、独立上下文做盲审、评测做回流」的可验证骨架。

**Architecture:** 五层单向依赖 `semantic ← generate ← gate ← verify ← feedback`。门禁用 AST 解析 SQL 而非正则；盲审输入是受限类型，字段上就传不过草稿结论；判定是三级枚举。

**Tech Stack:** Java 21、Maven 3.9、H2 2.2、JSqlParser 4.9、Jackson 2.17、JUnit 5。

**Spec:** `D:\myproject\openspec\changes\add-trustworthy-data-agent\`（proposal / specs / design / tasks）

## Global Constraints

- JDK 21：`maven.compiler.release=21`。终端 PATH 里可能先是 17，构建前须 `JAVA_HOME` 指向 21。
- 包名前缀：`com.example.dataagent`。
- 依赖只用：H2、JSqlParser、Jackson、JUnit 5。
- 门禁 MUST NOT 调用任何模型。
- 盲审输入 MUST NOT 含结论或推理字段。
- 判定 MUST 是三级：`PASSED` / `PARTIAL` / `FAILED`，不提供布尔转换。
- 注释用中文，解释「为什么」而不是「是什么」。
- 不修改 `ontology-platform` 与 `agent-platform`。

## Review Focus

- **SQL 注释里出现强制过滤**：`-- where is_test_account = 0` 不算过滤。AST 天然不含注释，需有测试钉住。
- **表别名与大小写**：`WHERE t.is_test_account = 0` 与 `WHERE IS_TEST_ACCOUNT = 0` 必须同判。
- **子查询 / CTE 里的过滤**：过滤写在 CTE 里且确实作用于结果时，必须判为合规。
- **空结果**：SQL 成功但零行，最危险（模型会硬编结论），必须拦下。
- **盲审被草稿带跑**：输入类型若含结论字段，物理隔离就形同虚设。
