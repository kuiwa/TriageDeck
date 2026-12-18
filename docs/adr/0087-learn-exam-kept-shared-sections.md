# ADR-0087 全题集保留共享材料大题并改为结构化展示

- 状态：已实施（待确认/提交）
- 日期：2026-12-18
- 影响：学习中心试卷视图与页面下方「全题集」
- 依据：任务 165/166（`.local/prompt_1218.md`）

## 背景

任务 165 反馈：任务 `eb78402a` 的「完整试卷」正常，但切换「全题集」后第五大题（完成短文）、
第六大题（补全对话）整段丢失。任务 166 追问完整试卷旁的「全题集」标签与页面下方「全题集」的关系。

排查：
- 完整试卷旁的「全题集」来自结构化 `ExamDocument`（按 `removedIds` 过滤）；页面下方「全题集」来自
  `learn_annotation`（OCR 题块分组，同错题集），两者数据源与粒度不同。
- `eb78402a` 的第五/第六大题在 `ExamDocument` 中 `questions=0`，内容全部在 `section.shared`；
  `ExamDocumentView` kept 模式只保留有小题的大题，因此整段被过滤。
- 页面下方「全题集」只显示孤立题块，没有大题标题与共享题干，用户确认必须改为结构化展示。

## 决策

1. `ExamDocumentView` 增加 `sectionHasKeptContent`：kept 模式保留「有未移除小题」或
   「无小题但有共享材料」的大题，渲染其标题与共享材料；有小题但全部被移除的大题仍整段隐藏。
   `keptCount` 将无小题但有共享内容的大题按 1 题统计。
2. `ExamDocumentView` 增加 `initialMode`、`showModeSwitch` 属性，供页面下方复用：
   以 kept 模式展示同一份结构化试卷（大题标题、共享材料、题干/选项、图片/表格、移除/保留、打印）。
3. 页面下方「全题集」由 `QuestionBookSection`（标注题块）改为复用 `ExamDocumentView`；
   错题集暂保持现状，按阶段 3（错题集 + 手工标注覆盖层）统一改造。

## 契约/代码改动清单

- 前端：`frontend/src/learn/components/ExamDocumentView.tsx`、`frontend/src/learn/LearnApp.tsx`
- 文档：`docs/adr/0087-learn-exam-kept-shared-sections.md`、`docs/plan/learn-exam-restore.md`
- 无后端/契约变更。

## 测试计划

- `cd frontend && npm run build` 通过。
- 本地确认任务 `eb78402a`：完整试卷旁「全题集」与页面下方「全题集」均显示第五/第六大题及共享短文/对话。

## 替代方案

- 在标注题集上补大题标题与共享题干：仍需与结构化试卷同步，且与阶段 3 覆盖层重叠，返工风险高。
- 只修 kept 过滤不改页面下方全题集：页面下方仍缺大题与共享题干，不满足要求。

## 后果

- 正面：两个「全题集」展示一致，第五/第六大题不再丢失；共享材料保留。
- 负面：页面下方全题集暂时不再提供标注题块的编辑/合并/拖拽入口（错题集仍保留）；改动小且可逆。

## 提交记录

- commit-id：待提交（仅前端，按 prompt_1218 本地确认后推送）
- 提交信息：`T165(learn): 全题集保留共享材料大题并改为结构化展示`
