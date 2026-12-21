# ADR-0111 题集视图渲染性能优化（多页多题切换卡顿）

- 状态：已实施
- 日期：2026-12-21
- 影响：`frontend/src/learn/components/ExamDocumentView.tsx`、`frontend/src/learn/components/QuestionTextView.tsx`、`frontend/src/learn/learn.css`、`frontend/src/learn/LearnApp.tsx`

## 背景

作业页面/错题较多时，在「图片 / 错题集 / 全题集 / 完整试卷」之间切换明显卡顿。排查到：
1. 切换标签触发 `TasksPanel` 重渲染，`ExamDocumentView` 每次完整重建整棵试卷树（所有页/大题/题块/配图），
   `QuestionTextView` 对含 `<table>` 的文本每次渲染都重新跑正则 + `DOMParser`；
2. 每次渲染都重新计算 `keptCount/wrongCount/selectableQuestions/selectedSet` 并遍历全部页与题；
3. 多页长文档即使隐藏/屏外也全量布局与绘制；`ExamImage` 所有图片同时解码；
4. 隐藏视图仍随父组件同步重渲染。

## 决策

1. `ExamDocumentView` 用 `useMemo` 缓存派生数据（`pages`/`removedIds`、计数、可选题目、选中集合），
   并用 `useMemo` 缓存视图主体 `documentBody`：仅在文档、模式、编辑态、选中态等数据依赖变化时重建，
   切换标签（`active`）或不相关状态变化复用同一 React 元素，React 跳过整棵子树协调（ADR-0111）。
2. `QuestionTextView` 改为 `memo` + 按 `text` 缓存表格解析结果；`ExamImage` 改为 `memo` 并加 `loading="lazy" decoding="async"`。
3. CSS：`.exam-page` 加 `content-visibility: auto; contain-intrinsic-size: auto 600px`，多页时只布局/绘制视口附近页；
   `@media print` 中恢复 `content-visibility: visible` 避免打印丢页。
4. 切换题集标签的 `setExamTab`/`setExamDocTaskId` 放入 `startTransition`，长渲染不阻塞点击反馈。

## 契约/代码改动清单

- `frontend/src/learn/components/ExamDocumentView.tsx`：useMemo 派生计算与 `documentBody`、`ExamImage` memo + 懒加载
- `frontend/src/learn/components/QuestionTextView.tsx`：`memo` + 表格解析缓存
- `frontend/src/learn/learn.css`：`.exam-page` 的 `content-visibility` 与打印回退
- `frontend/src/learn/LearnApp.tsx`：题集标签切换使用 `startTransition`

## 测试计划

- `cd frontend && npm run build`
- 多页多题作业下反复切换「图片 / 错题集 / 全题集 / 完整试卷」：切换无卡顿；
  试卷模式（错题/全题/完整）下复选框选择、编辑内容、显示/隐藏手写答案仍正常；
  打印错题集/全题集/完整试卷页数与内容正常（含屏外页）。

## 后果

- 正面：切换标签时整棵试卷树不再重建；单题文本解析缓存；屏外页跳过布局绘制；图片按需解码。
- 负面：`documentBody` 依赖列表需随渲染依赖维护；超长文档（数十页）DOM 仍全量存在（可后续再虚拟化）。

## 提交记录

- commit-id：0cc1da3
- 提交信息：`perf(learn): 题集视图渲染优化，减少切换标签卡顿 [ai-generated]`
