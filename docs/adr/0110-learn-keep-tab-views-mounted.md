# ADR-0110 题集标签切换保持视图挂载（避免重复加载 blob 图片）

- 状态：已实施
- 日期：2026-12-21
- 影响：`frontend/src/learn/LearnApp.tsx`、`frontend/src/learn/components/AnnotationCanvas.tsx`、`frontend/src/learn/components/ExamDocumentView.tsx`

## 背景

作业详情「图片 / 错题集 / 全题集 / 完整试卷」此前用条件渲染 + `key={taskId-examTab}` 切换：
每次切换都会卸载重建视图，图片预览 `<img>` 重新挂载，浏览器网络面板会再次出现 `blob:` 请求（本地 objectURL，
不经过后端，但会重新解码、闪一下，并反复产生 DevTools 记录）。切换错题集/全题集/完整试卷时 `ExamDocumentView`
也会整体重建，试卷配图同样重新加载。

## 决策

1. `AnnotationCanvas`、`ExamDocumentView` 增加 `active?: boolean`：隐藏时用 `display: none` 保持挂载，
   并仅在 `active` 时渲染挂到「更多操作」卡片的 portal 与标注编辑浮层，避免隐藏视图的按钮/浮层串到其它标签。
2. 作业详情中 `AnnotationCanvas` 常驻挂载，`active={examTab === "images"}`；
   `ExamDocumentView` 在首次进入非图片标签后保持挂载（`examDocTaskId` 记录已挂载的作业），切换标签只同步 `initialMode`，
   `key` 只按作业 id，不再含标签；切回图片只是隐藏，不重建。
3. 关闭作业详情 / 切换作业时按原逻辑卸载对应视图。

## 契约/代码改动清单

- `frontend/src/learn/LearnApp.tsx`：移除条件渲染与 `examTab` key，新增 `examDocTaskId` 挂载标记、标签切换同步
- `frontend/src/learn/components/AnnotationCanvas.tsx`：`active` 控制显示与 portal
- `frontend/src/learn/components/ExamDocumentView.tsx`：`active` 控制显示与 portal，`initialMode` 变化同步内部 `mode`

## 测试计划

- `cd frontend && npm run build`
- 打开作业详情后反复切换「图片 / 错题集 / 全题集 / 完整试卷」，DevTools 中不再反复出现 `blob:` 图片请求，
  图片与题目无闪烁；「更多操作」卡片按钮随标签正确切换；在图片页选中的标注编辑浮层切到其它标签后不显示，切回仍可继续编辑。

## 后果

- 正面：切换标签零重复图片加载；保留图片页未保存的编辑状态与试卷视图滚动/模式。
- 负面：两个视图同时挂载会多占少量内存；隐藏期间仍监听部分事件/尺寸变化，但均为轻量。

## 提交记录

- commit-id：0cc1da3
- 提交信息：`perf(learn): 题集标签切换保持视图挂载避免重复加载图片 [ai-generated]`
