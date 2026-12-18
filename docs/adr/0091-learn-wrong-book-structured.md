# ADR-0091 学习中心：阶段 3 结构化错题集与错题判定覆盖层

- 状态：已实施
- 日期：2026-12-18
- 影响：`learn` 模块结构化试卷文档判定、标注状态、任务 controller、前端完整试卷/全题集/错题集视图、标注画布
- 依据：任务 #159 阶段 3（`docs/plan/learn-exam-restore.md` §3.3）

## 背景

阶段 1/2 已完成结构化试卷与全题集；阶段 3 要求错题集只保留错题并带上所属大题标题、说明、共享材料与完整题干/选项/配图。
此前错题集仍由 `learn_annotation` 题块列表拼装，与结构化大题/材料割裂，且没有人工改判错题状态的入口。

## 决策

1. **结构化错题集**：下方「错题集」改为复用 `ExamDocumentView` 的 `wrong` 模式，只渲染 `status=WRONG` 的小题及其所属大题标题、
   共享材料（短文/表格/图片）与完整内容块；支持编辑开关、勾选题目打印与打印错题集。原 `QuestionBookSection` 仅用于错题集的旧实现移除。
2. **错题判定派生**：`ExamQuestion` 读取时派生 `pageOrdinal`、`status`（WRONG/CORRECT/UNSURE/null）与 `statusSource`
   （`MODEL` AI 判定 / `MANUAL` 手工标注 / `OVERRIDE` 人工改判）；不写入 OCR 原文。
3. **标注几何绑定**：新增 `ExamQuestionStatusResolver`，把标注框按重叠面积/中心归属到同一页的结构化小题
   （跨页合并的小题按 `pageOrdinal` 绑定）；同一小题有多标注时优先 `WRONG`，手工 `CORRECT` 高于模型 `WRONG`。
4. **人工改判覆盖层**：`ExamDocument` 增加 `statusOverrides[]`（`{questionId, status, updatedAt}`），只保存覆盖值；
   新增 `PUT /api/learn/tasks/{taskId}/document/question-status`（`status` 可为 WRONG/CORRECT/UNSURE，`null`/空/`AUTO` 清除覆盖恢复自动）。
   完整试卷/全题集/错题集在编辑开关打开时可对单题「标记错题 / 标为正确 / 恢复自动」。
5. **手工标注可改判**：图片标注编辑表单增加「判定」下拉（错题/正确题/待确认），保存后参与结构化错题判定；
   删除标注仍按 ADR-0073 记为正确。内容块编辑/还原沿用 ADR-0089 的 `originalText` 覆盖层。

## 契约/代码改动清单

- 后端：`ExamDocument`（statusOverrides、ExamQuestion pageOrdinal/status/statusSource）、`ExamQuestionStatusResolver`（新）、
  `ExamStructureBuilder`（写入 pageOrdinal）、`ExamDocumentIds`、`LearnExamService`（applyQuestionStatuses、setQuestionStatus、聚合覆盖层）、
  `LearnTaskService`（enrichDocument、setExamQuestionStatus）、`LearnTaskController`（#77）、`LearnExamQuestionStatusRequest`（新）
- 前端：`api.ts`（ExamQuestion 派生字段、statusOverrides、setExamQuestionStatus）、`ExamDocumentView.tsx`（wrong 模式、判定标签、标记错题/正确/恢复自动）、
  `LearnApp.tsx`（错题集改结构化视图、移除旧 `QuestionBookSection`）、`AnnotationCanvas.tsx`（判定下拉）、`learn.css`
- 文档：`docs/02b-contract.md`（#64/#77）、`docs/api/openapi.yaml`、`frontend/src/shared/api/schema.d.ts`、`docs/plan/learn-exam-restore.md`
- 测试：`ExamQuestionStatusResolverTest`（新：几何绑定、手工优先、覆盖与恢复、跨页）、`LearnExamServiceTest`（覆盖层持久化/清除、派生状态）

## 测试计划

- `./gradlew :learn:test`
- `python3 .github/skills/local-pipeline-test/scripts/run_master_pipeline_test.py`
- `cd frontend && npm run build`

## 替代方案

- 继续用 `learn_annotation` 列表作为错题集：缺少大题/共享材料与完整配图，与阶段 2/4 割裂，拒绝。
- 把判定直接写回 OCR 原文/标注：无法保留原始判定与恢复自动，拒绝（覆盖层方案与计划 §3.3 一致）。

## 后果

- 正面：错题集与完整试卷共用分层视图；可人工改判并恢复自动；AI 判定/手工标注来源可见；不新增表或 DDL。
- 负面：判定为读取时派生，历史任务需重新分析/回建文档（旧文档无 `pageOrdinal` 时退化为所在页匹配）；
  手工改框与结构化题的绑定为几何近似（单题取最大重叠），复杂一框多题场景仍依赖阶段 4 精细化。

## 提交记录

- commit-id：`3348c77`
- 提交信息：`T159-stage3(learn): 结构化错题集与错题判定覆盖层`
