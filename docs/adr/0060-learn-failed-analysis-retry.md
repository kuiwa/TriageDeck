# ADR-0060 识别失败不消耗重试配额

- 状态：已实施（仓库侧）
- 日期：2026-12-15
- 影响：`:learn`（`LearnTaskRepository`、`LearnTaskService`、`LearnAnalysisService`、测试）
- 依赖：ADR-0056（识别次数限制）、ADR-0059（#97 SQL 修复）

## 背景

- #97 期间因 `BadSqlGrammarException` 识别失败的任务（如 `语文三单元（副本）`）`analysis_count=2`，
  而 `canReanalyze` 只看次数 `<2`，导致修复上线后用户无法重试；同时 `markAllImagesAnalyzed` 在识别开始前就标记，
  失败时图片也无法单页重识别。

## 决策

- 识别失败（异常 / 无图片）时归还本次 `analysis_count`；图片 `analyzed_at` 仅在成功落库后标记。
- `canAnalyze`：`FAILED` 状态始终允许再次识别（不受次数限制），`ANALYZING` 不允许。
- 日志 detail 记录异常 message 便于排查（不含请求体/凭证）。

## 契约/代码改动清单

- `learn/src/main/java/com/triagedeck/learn/repo/LearnTaskRepository.java`
- `learn/src/main/java/com/triagedeck/learn/service/LearnTaskService.java`
- `learn/src/main/java/com/triagedeck/learn/service/LearnAnalysisService.java`
- 测试：`LearnTaskServiceTest`、`LearnSqlIT#should_decrement_analysis_count_without_going_negative`

## 测试计划

- `./gradlew :learn:test --tests '*LearnTaskServiceTest*' --tests '*LearnSqlIT*'`。

## 替代方案

- 手工在数据库把失败任务 `analysis_count` 改回 0：只解决存量，不解决今后失败卡死，不采用。

## 后果

- 正面：失败任务可直接重试；失败不占次数；图片可单页重新识别。
- 负面：失败任务可无限重试（仅失败态），正常任务仍保持最多 2 次。

## 提交记录

- commit-id：910d2d976c937fe9cc766201bb161a59c03e8ebe（PR #103，合并提交）
- 提交信息：`T97(learn): 识别失败不消耗重试配额`
