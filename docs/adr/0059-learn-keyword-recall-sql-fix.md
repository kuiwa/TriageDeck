# ADR-0059 关键词召回 SQL 语法修复

- 状态：已实施（仓库侧）
- 日期：2026-12-15
- 影响：`:learn`（`LearnTextbookRepository`、`LearnSqlIT`）
- 依赖：ADR-0058（关键词召回）

## 背景

- #97：线上识别报错 `analysis failed: BadSqlGrammarException`。Postgres 日志显示 `recallByKeywords` 拼接的 WHERE 以 `(0(c.path ilike ...` 开头：
  两个重载的 `where` 构建器初始化为 `"0"`（应为空），第一个关键词前没有 `or`，导致所有需要关键词召回的 WRONG 题块在落库前抛 SQL 语法错误。
- 既有单测用 `StubRepository` 覆盖方法，未覆盖真实 SQL，因此未被发现。

## 决策

- 将 `LearnTextbookRepository#recallByKeywords` 两个重载的 `where` 构建器改为空字符串，依赖 `i > 0` 追加 ` or `。
- `LearnSqlIT` 新增 `should_recall_by_keywords_without_sql_error`：真 Postgres + Flyway 造教材/章节/知识点/切片，覆盖教材内与跨教材两个重载。

## 契约/代码改动清单

- `learn/src/main/java/com/triagedeck/learn/repo/LearnTextbookRepository.java`
- `learn/src/test/java/com/triagedeck/learn/repo/LearnSqlIT.java`

## 测试计划

- `./gradlew :learn:test --tests '*LearnSqlIT*' --tests '*LearnRetrievalServiceTest*'`。
- 上线后用失败任务重新识别，确认 `learn_model_annotations_replaced` 与章节关联恢复。

## 替代方案

- 仅在 `locate` 捕获 SQL 异常降级：会掩盖问题且丢失关键词召回，不采用。

## 后果

- 正面：关键词召回恢复；真实 SQL 有回归测试保护。
- 负面：单条 SQL 参数较多（最多 24 个关键词），后续可考虑拆分/简化查询。

## 提交记录

- commit-id：a69644b3d652fb6d6f7e4c38a14765f482dfe8a0（PR #102，合并提交）
- 提交信息：`T97(learn): 修复关键词召回 SQL 语法错误`
