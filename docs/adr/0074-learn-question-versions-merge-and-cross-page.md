# ADR-0074 题目版本/合并/排序与跨页题目拼接

- 状态：已实施
- 日期：2026-12-17
- 影响：`LearnTaskService`/`Repository`/`Controller`、`LearnAnalysisService`、`CrossPageQuestionMerger`、V17、`LearnApp`、`api.ts`、契约/OpenAPI/schema

## 背景

任务 #134、#142：
- 跨页题目（前页最后一题只有题干 A/B 选项、后页开头续接 C/D 选项）被拆成两道题，需要按页码拼接。
- 错题集/全题集需要允许编辑题目，编辑后作为新版本入库且原版本不删除；多次修改覆盖同一新版本（最多原始/修改两个版本）并可自由切换。
- 允许多题合并为一题，并支持拖拽调整题集顺序，合并后的新题存入数据库。

## 决策

1. **V17 字段**：`learn_annotation` 增加 `edited_question_text`、`active_version`（ORIGINAL/EDITED）、`merged_into`（自引用）、`sort_order`；历史 `DELETED` 回填为 `CORRECT`。
2. **编辑版本**：`PATCH /api/learn/tasks/{taskId}/annotations/{annotationId}/question`，`questionText` 写入 `edited_question_text` 并置 `EDITED`；重复编辑覆盖同一修改版本；`activeVersion` 仅切换展示版本。原始 `question_text` 永不覆盖。
3. **多题合并**：`POST /api/learn/tasks/{taskId}/annotations/merge` 按前端当前展示顺序拼接首题及各源题当前文本，写入首题修改版本并置 `EDITED`；其余源题保留原行并写 `merged_into=首题`，题集与统计排除被合并源题目。
4. **拖拽排序**：`PATCH /api/learn/tasks/{taskId}/annotations/order` 按数组顺序写 `sort_order`；查询按 `sort_order nulls last, created_at, id`。前端错题集/全题集共用任务级排序，拖拽后提交全量可见题目顺序。
5. **跨页拼接**：新增 `CrossPageQuestionMerger`，整任务分析按图片页码顺序收集候选：若前页最后一题有 A/B 等选项且后页首题无新题号、以更大选项字母开头，则把后页文本拼到前题 `questionText`，移除后页重复题块；单页识别不跨页。合并后的题目状态取两者较严重（任一 WRONG 即 WRONG），题型/题干/置信度取有效值。
6. **前端**：题集支持内联编辑、原始/修改版本切换、勾选多题合并、拖拽把手排序；显示、打印、题号均使用当前版本；编辑/合并/排序后刷新任务详情。

## 契约/代码改动清单

- `app/src/main/resources/db/migration/V17__learn_question_versions_merge_order.sql`。
- `LearnAnnotationView`（新增字段并保留旧构造器重载）、`LearnQuestionEditRequest`、`LearnQuestionMergeRequest`、`LearnQuestionOrderRequest`。
- `LearnAnnotationController`、`LearnTaskService#updateQuestion/mergeQuestions/reorderQuestions`、`LearnTaskRepository`。
- `CrossPageQuestionMerger`、`LearnAnalysisService#analyze`（整任务分析接入跨页合并）。
- `frontend/src/learn/LearnApp.tsx`（QuestionBookSection）、`frontend/src/learn/api.ts`、`learn.css`。
- `CrossPageQuestionMergerTest`；相关契约/OpenAPI/schema/文档更新。

## 测试计划

- `CrossPageQuestionMergerTest`：前页 A/B + 后页 C/D 合并为一题；后页新题号不合并；前题已有 A-D 时后页 A 不合并。
- `./gradlew :learn:test`（含 `QuestionBlockGrouperTest`、`LearnTaskStatsTest`、`LearnSqlIT`（Docker 可用时））。
- 前端 `npm run typecheck && npm run build`；手工验证版本切换、合并、拖拽排序与打印使用当前版本。

## 替代方案

- 为每个版本建独立表：超出「最多原始+修改两个版本」范围，增加查询与迁移成本，不采用。
- 合并时物理删除源题目：违背「原始版本不删除」要求，不采用。
- 跨页拼接在前端完成：打印/统计/编辑均需重复逻辑且无法持久化，不采用。

## 后果

- 正面：题目纠正可追溯、可回退；多题合并与排序可持久化；跨页题目在题集中完整展示。
- 负面：跨页合并只保留前页题块位置，后页续接部分不再单独生成标记框；如后续需要后页框，可在 `merged_into` 源记录上扩展展示。

## 提交记录

- commit-id：`0f1ff56`
- 提交信息：`T127-143(learn): 详情统计、题集标注交互、题目版本合并与跨页打印修复`
