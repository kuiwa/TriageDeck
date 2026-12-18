# ADR-0095 学习中心：阶段 4 规则去手写

- 状态：已实施
- 日期：2026-12-18
- 影响：`learn` 结构化试卷文档读取派生、文档接口、前端全题集/错题集视图、契约/OpenAPI
- 依据：任务 #159 阶段 4（`docs/plan/learn-exam-restore.md` §3.4）

## 背景

阶段 1/2/3 已交付完整试卷、全题集与结构化错题集，但全题集/错题集直接复用 OCR 原文，
学生手写的答案仍混在题目里：
- 题号前手写答案前缀：`(B) 11.`、`（A）12.`、`B11.`、`(0) 4.`；
- 括号/横线内单字母答案：`(A)`、`（ B ）`、`__B__`；
- 独立答案行与题号+答案块：`6. 7. B 8. A ...`、`26. C`（规范化后成为整题合成题的块）。

完整试卷仍需保留原文（用于核对原件），去手写主要作用于全题集/错题集与打印。

## 决策

1. **读取时派生，不写 OCR 原文**：新增 `ExamHandwritingCleaner`，在 `LearnExamService.loadDocument`
   （merge → normalize → assignIds 之后）为每个块派生 `cleanText`，仅当清洗结果与 `text` 不同时非空，不落库、不改 `text`。
2. **默认显示范围**：完整试卷始终显示原文；全题集/错题集默认显示去手写文本，顶部可切换「去手写 / 原文」，打印跟随当前状态。
3. **规则清洗**（先做规则，视觉模型辅助留到后续）：
   - 去掉题号前手写答案前缀（`(B) 11.` / `（A）12.` / `B11.` / `(0) 4.`），保留题号与题干；
   - 括号/横线内单字母答案替换为空白（`( )`、`（ ）`、`____`）；
   - 独立答案行中的单字母答案替换为空白、`26. C` 类答案块改为 `26. ____`。
4. **保护规则**：不改写人工编辑块（`originalText != null`）、被恢复原文的块、图片、表格、装饰块与页眉页脚；
   不误删分数说明 `(共5小题;每小题1分,计5分)`、非单字母括号 `(最可能的)`、印刷选项 `A. ... B. ... C. ...` 与题号。
5. **按块恢复**：`ExamDocument` 增加 `handwritingRestoredIds[]`（`CURRENT_VERSION` 升至 4，旧 JSON 缺省为空）；
   新增 `PUT /api/learn/tasks/{taskId}/document/handwriting`（`{blockId, restore}`），只写 `handwritingRestoredIds`。
   编辑开关打开时，有 `cleanText` 或已恢复的块显示「保留原文 / 恢复去手写」。
6. 不新增表/DDL。

## 契约/代码改动清单

- 后端：`ExamDocument`（`cleanText`、`handwritingRestoredIds`、CURRENT_VERSION=4）、`ExamHandwritingCleaner`（新）、
  `LearnExamService`（`loadDocument` 接入清洗、`setHandwritingRestored`）、`LearnTaskService`（`setExamBlockHandwriting`）、
  `LearnTaskController`（#79）、`LearnExamBlockHandwritingRequest`（新）、`ExamDocumentIds`/`ExamQuestionStatusResolver`（透传字段）
- 前端：`api.ts`（ExamBlock.cleanText、ExamDocument.handwritingRestoredIds、`setExamBlockHandwriting`）、
  `ExamDocumentView.tsx`（去手写/原文切换、按块保留原文/恢复去手写、打印跟随当前状态）
- 文档：`docs/02b-contract.md`（#64/#79、`document_json`）、`docs/api/openapi.yaml`、`frontend/src/shared/api/schema.d.ts`、
  `docs/plan/learn-exam-restore.md`
- 测试：`ExamHandwritingCleanerTest`（新：前缀/括号/横线/答案行/答案块/保护规则）、`LearnExamServiceTest`（派生与恢复持久化）

## 测试计划

- `./gradlew :learn:test`
- `python3 .github/skills/local-pipeline-test/scripts/run_master_pipeline_test.py`
- `cd frontend && npm run build`

## 替代方案

- 清洗结果写回 `document_json.text`：破坏原文与核对需求，无法按块恢复，拒绝。
- 在 OCR 阶段预先去掉手写：规则层可迭代且可恢复，OCR 原文应保持不动，拒绝。
- 完整试卷也默认去手写：与「完整试卷保留原文核验」冲突，改为全题集/错题集默认清洗、可切换。

## 后果

- 正面：全题集/错题集与打印默认不含手写答案；可一键切回原文并按块恢复；不改原始 OCR 数据，不新增表。
- 负面：视觉模型辅助识别横线/括号内手写与手写文字块尚未实现（后续迭代）；规则基于行文本，复杂手写混排仍可能残留。

## 提交记录

- commit-id：`122c209`
- 提交信息：`T159-stage4(learn): 规则去手写与按块恢复`
