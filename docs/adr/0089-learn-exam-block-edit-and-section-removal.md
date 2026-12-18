# ADR-0089 学习中心：结构化内容块编辑、图片并排与大题移除

- 状态：已实施
- 日期：2026-12-18
- 影响：`learn` 模块结构化试卷文档、`ExamDocument` 契约、任务 controller、前端完整试卷/全题集视图
- 依据：任务 #168（bugfix）

## 背景

任务 167 完成分层拆分后，全题集下方视图统一为结构化试卷视图，出现两个问题：
1. 大题（section）没有移除/恢复入口，共享材料大题无法从全题集排除；
2. 阶段 2 之前处于下方全题集的题目编辑（改文字、还原）随统一视图被移除；且参数 167 后新增的分层资料/图片块无法调整。

## 决策

1. **大题移除**：`removedIds` 同时支持 section ID（`containsTarget` 增加 section.id 判断）；完整试卷视图所有 `kind=section` 大题提供「移除/恢复」，全题集 kept 模式与打印过滤已移除大题；`kind=part` 部分标题不可移除。
2. **内容块编辑**：`ExamBlock` 增加 `originalText`（首次改文字时保存原文）与 `inline`（图片与相邻图片并排），字段追加且旧文档缺省为 null/false，向后兼容。
   - `PATCH /api/learn/tasks/{taskId}/document/blocks/{blockId}`：`text` 修改文字、`restore` 还原原文并清空 `originalText`、`inline` 切换图片并排、`move=up|down` 在容器内移动块。
   - `POST /api/learn/tasks/{taskId}/document/blocks`：向大题资料（section）或小题（question）在指定块后/末尾追加文字块。
   - 只修改 `learn_exam_document.document_json`，不删除原始 OCR 内容，可还原；复制任务保留 `originalText`/`inline`。
3. **前端 `ExamDocumentView`**：每个内容块提供编辑/还原原文/上移/下移/添加文字；图片块提供「与上图并排/取消并排」；连续 inline 图片以 flex 同行渲染。下方「全题集」使用同一视图，编辑操作同样可用。

## 契约/代码改动清单

- 后端：`ExamDocument.ExamBlock`（originalText / inline / withText / withInline）、`ExamDocumentIds`、`LearnExamService`（updateBlock / addBlock / section removal）、`LearnTaskService`、`LearnTaskController`、`LearnExamBlockUpdateRequest` / `LearnExamBlockAddRequest`（新）
- 前端：`api.ts`（ExamBlock 新字段、updateExamDocumentBlock、addExamDocumentBlock）、`ExamDocumentView.tsx`（块编辑/移动/并排、大题移除）、`learn.css`
- 文档：`docs/02b-contract.md`（#64/#66/#75/#76）、`docs/api/openapi.yaml`、`frontend/src/shared/api/schema.d.ts`
- 测试：`LearnExamServiceTest`（大题移除、文字编辑与还原、并排与移动、追加文字块）、`ExamDocumentIdsTest`（编辑字段保留）

## 测试计划

- `./gradlew :learn:test`（含新增用例）
- `python3 .github/skills/local-pipeline-test/scripts/run_master_pipeline_test.py`
- `cd frontend && npm run build`

## 替代方案

- 复用旧 `learn_annotation` 编辑器：只覆盖标注题块，无法编辑分层资料/图片，也无法对大题移除，拒绝。
- 改写 OCR 原文：破坏原始内容且不可还原，拒绝。

## 后果

- 正面：分层资料与图片可编辑调整、大题可移除恢复、原文可还原；文档字段追加向后兼容。
- 负面：`ExamDocument` 文档 JSON 体积略增（仅编辑过的块有 originalText）。

## 提交记录

- commit-id：`d55a034`
- 提交信息：`T168(learn): 结构化内容块编辑、图片并排与大题移除`
