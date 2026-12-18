# ADR-0092 学习中心：兼容 OCR 丢失括号的手写答案前缀（B11.）

- 状态：已实施
- 日期：2026-12-18
- 影响：`learn` 模块结构化切题、OCR 题块分组、跨页题目拼接
- 依据：任务 #171（bugfix）

## 背景

任务 `396beee4-6452-44aa-af48-6db2008d54ae` 第 1 页 OCR 把手写答案前缀 `(B) 11.` 识别为 `B11. What's Sarah like?`。
阶段 1 的图片 AI 标注能识别出第 11 题，但结构化试卷没有该题：原题号正则只支持 `11.`、`(A) 11.`、`（A）11.`，
不识别无括号的 `B11.`，导致该题被当作上一题的续行/共享材料；阶段 3 的几何绑定也因此找不到第 11 题。

## 决策

1. 三处题号正则统一扩展：在原有可选括号答案前缀之外，支持无括号的单字母答案前缀紧跟题号
   （`[A-Fa-f]\s*(?=\d)`，如 `B11.`、`A12.`、`B 11.`），不影响选项行 `B. good`（字母后是点号）和答案行。
2. `ExamStructureBuilder` 识别后题号取数值部分 `11`，题干保留 OCR 原文 `B11. What's Sarah like?`；
   后续 A/B/C 选项按行归属到该题。
3. `QuestionBlockGrouper`、`CrossPageQuestionMerger` 同步使用相同前缀规则，保证 OCR 题块与跨页拼接口径一致。

## 契约/代码改动清单

- 后端：`ExamStructureBuilder`、`QuestionBlockGrouper`、`CrossPageQuestionMerger` 题号正则；无接口/DDL 变更。
- 测试：`ExamStructureBuilderTest`（`B11.` 独立成题与选项归属）、`QuestionBlockGrouperTest`（`B11.` 题块起点）、
  `CrossPageQuestionMergerTest`（`B11.` 不被误并入上一题）。
- 文档：本 ADR、`docs/ai-log/T171.md`、`docs/plan/learn-exam-restore.md`。

## 测试计划

- `./gradlew :learn:test`
- `python3 .github/skills/local-pipeline-test/scripts/run_master_pipeline_test.py`
- 历史任务需重新分析或复制任务后生成新文档才能看到第 11 题。

## 替代方案

- 只在前端对 `B11.` 做展示兼容：无法解决结构化小题、错题集与阶段 4 的题号识别，拒绝。
- 交给 LLM 纠正题号：不可控且有成本，规则即可覆盖，拒绝。

## 后果

- 正面：丢失括号的手写答案前缀题号可独立成题，阶段 3 错题可绑定；不改原始 OCR 文本。
- 负面：极少数以单字母开头且紧跟数字的正文行（如 `A1` 型号）可能被识别为题号，概率低，可后续按上下文收紧。

## 提交记录

- commit-id：`a306efd`（回填待下次提交一并推送）
- 提交信息：`T171(learn): 兼容丢失括号的手写答案前缀题号`
