# ADR-0062 错题集完整题目（OCR 题块含选项）

- 状态：已实施
- 日期：2026-12-16
- 影响：`:learn`（`OcrMarkupParser`、`QuestionBlockGrouper`、`LearnAnalysisService`、`LearnTaskRepository`、`LearnTaskService`、`LearnAnnotationView`）、`V15`、前端错题集展示
- 关联：ADR-0021（错题集，0061）

## 背景

#106：错题集此前只显示 `stem`（模型抽取的题干，≤500 字），没有答案选项，打印复习时题目不完整。`OcrMarkupParser` 还会直接跳过 `list` 类型块，选项组的原文可能丢失。

## 决策

1. `V15__learn_annotation_question_text.sql` 增加 `learn_annotation.question_text text not null default ''`，保存 OCR 题块完整原文（含选项）；`stem` 继续保留给教材检索（≤500 字）。
2. `OcrMarkupParser` 不再跳过有正文的 `list` 块（空块仍跳过）；`QuestionBlockGrouper` 将选项行（A–F/带括号）即使行距较大也并入上一题块。
3. `LearnAnalysisService` 候选记录携带 `questionText` = OCR 题块原文；模型判定只更新 `stem/题型/错因`，不覆盖完整题目；落库写 `question_text`（手工标注回退 stem→label）。
4. 详情读取时，旧数据 `question_text` 为空：按该图 `ocr_blocks_json` 重新分组，取与标注框重叠最多的题块原文回推；失败回退 `stem/label`。
5. 前端 `Annotation.questionText` 优先用于错题集，保留换行/选项排版。

## 契约/代码改动清单

- 迁移：`app/src/main/resources/db/migration/V15__learn_annotation_question_text.sql`
- 后端：`OcrMarkupParser`、`QuestionBlockGrouper`、`LearnAnalysisService`、`LearnTaskRepository`、`LearnTaskService`、`LearnAnnotationView`
- 前端：`frontend/src/learn/api.ts`、`LearnApp.tsx`（错题集）
- 契约与生成物：`docs/02b-contract.md`、`docs/api/openapi.yaml`、`frontend/src/shared/api/schema.d.ts`

## 测试计划

- `OcrMarkupParserTest`：保留带正文的 list 块；`QuestionBlockGrouperTest`：选项行并入上一题。
- `LearnSqlIT#should_store_and_read_question_text`：读写 `question_text`。
- `./gradlew :learn:test --offline`、`npm run typecheck && npm run build`。

## 替代方案

- 仅把 `stem` 上限调大：模型仍可能省略选项，且会破坏 500 字检索字段语义，不采用。
- 新建独立题目表：现有标注表已逐题存储，重复维护，不采用。

## 后果

- 正面：错题集题目完整（含选项），旧任务也可回推。
- 负面：`V15` 需部署；详情对旧标注会读取一次 OCR 诊断（仅缺 `question_text` 时）。

## 提交记录

- commit-id：d3940e4（本批次统一提交）
- 提交信息：`T106(learn): 错题集提取完整题目（含选项）`
