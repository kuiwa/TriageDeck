# ADR-0085 学习中心试卷复原阶段 2：全题集筛选（移除/保留题目）

- 状态：已实施（待提交）
- 日期：2026-12-17
- 影响：`learn` 模块结构化试卷文档、`ExamDocument` 契约、任务 controller、前端完整试卷/全题集视图
- 依据：`docs/plan/learn-exam-restore.md` §3.2、任务 #159 阶段 2

## 背景

阶段 1（ADR-0082）已交付完整试卷结构化文档；阶段 2 要求全题集可对题目「移除/保留」，
移除只影响展示与打印，不删原始数据，刷新后保持且可恢复。

## 决策

1. **稳定 ID**：`ExamDocument.ExamQuestion` 与 `ExamBlock` 增加 `id`（UUID）。新建文档由
   `ExamDocumentIds.assignIds` 生成确定性 UUID（基于 `imageId` 与页内位置，重算结果一致）；
   旧文档读取时自动补齐缺失 ID，不重新识别即可操作。
2. **状态持久化**：`ExamDocument` 增加 `removedIds`（UUID 列表），直接保存在
   `learn_exam_document.document_json` 中，**不新增表/字段**；移除/恢复只修改 JSON，不删除任何题目或块原文。
3. **接口**：新增 `PUT /api/learn/tasks/{taskId}/document/removed`（权限 `learn:write`），请求体
   `{targetId, removed}`，返回更新后的 `ExamDocument`；目标 ID 不属于该任务文档返回 404。
   同步 `docs/02b-contract.md`、`docs/api/openapi.yaml`、`frontend/src/shared/api/schema.d.ts`。
4. **前端**：`ExamDocumentView` 增加「完整试卷 / 全题集（N 题）」切换；完整试卷视图可逐题「移除/恢复」，
   已移除题目保留占位与恢复按钮；全题集视图只显示未移除题目，按原大题层级与共享材料渲染；
   「全题集」打印只打印保留题目，题目/块被移除时自动过滤对应内容，打印仍保留 `break-inside: avoid`。
5. 该阶段只处理结构化试卷文档；标注题集（错题集/全题集标注列表）与阶段 3 手工标注覆盖层的联动在阶段 3 处理。

## 契约/代码改动清单

- 后端：`ExamDocument`（id / removedIds）、`ExamDocumentIds`（新）、`ExamStructureBuilder`、
  `LearnExamService`（loadDocument 补 ID、setRemoved、复制保留 removedIds）、`LearnTaskService`、
  `LearnTaskController`、`LearnExamDocumentRemovedRequest`（新）
- 前端：`api.ts`（ExamQuestion/ExamBlock id、removedIds、setExamDocumentRemoved）、
  `ExamDocumentView.tsx`（视图切换、移除/恢复、全题集打印）、`LearnApp.tsx`、`learn.css`
- 文档：`docs/02b-contract.md`、`docs/api/openapi.yaml`、`frontend/src/shared/api/schema.d.ts`、`docs/plan/learn-exam-restore.md`
- 测试：`ExamStructureBuilderTest`（ID 非空）、`ExamDocumentIdsTest`（新，确定性与旧文档补 ID）、
  `LearnExamServiceTest`（新，移除/恢复持久化与 404 场景）

## 测试计划

- `./gradlew :learn:test`（含 SQL IT）
- `cd frontend && npm run build`
- 确认完整试卷/全题集切换、移除恢复、刷新保持、全题集打印过滤。

## 替代方案

- 新增 `learn_exam_removed` 表：需要迁移且增删记录更重；JSON 内 `removedIds` 已足够且可随文档复制/删除清理。
- 在标注列表上做移除：阶段 2 要求的是完整试卷层级筛选，标注列表只覆盖识别框，不作为主数据源。

## 后果

- 正面：全题集可筛选且可恢复，不改原始 OCR；接口与类型更新清晰；旧文档自动兼容。
- 负面：`ExamDocument` 版本升到 2；旧任务若从未生成文档仍需回建。

## 提交记录

- commit-id：`8fde177`
- 提交信息：`T159(learn): 试卷复原阶段 2 全题集移除/保留`
