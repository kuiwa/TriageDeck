# ADR-0106 修复懒加载详情后题集视图不显示（错题集/全题集/完整试卷）

- 状态：已实施
- 日期：2026-12-21
- 影响：`frontend/src/learn/LearnApp.tsx`（`TasksPanel` 的试卷文档加载 effect）

## 背景

ADR-0104 改为列表只加载摘要、选中任务后再懒加载完整详情（`Task.detailed`）。实测选中作业后「错题集」「全题集」「完整试卷」三个视图全部不显示。

根因：`TasksPanel` 中加载 `examDocument` 的 `useEffect` 依赖数组只有 `[activeTask?.id, activeTask?.status]`。
选中任务时 `activeTask` 先是摘要（`detailed: false`），该 effect 提前 `return` 并把 `examDocument` 置空；
详情请求完成后 id/status 未变化，effect 不会重跑，`examDocument` 一直为 null，三个题集视图都落到空提示。

## 决策

在 `examDocument` 加载 effect 的依赖中加入 `activeTask?.detailed`，摘要态 → 详情态切换时重新拉取试卷文档。

## 契约/代码改动清单

- `frontend/src/learn/LearnApp.tsx`：`useEffect` 依赖补充 `props.activeTask?.detailed`

## 测试计划

- `cd frontend && npm run build`
- 本地/线上验证：选中作业后切换错题集、全题集、完整试卷均能正常显示内容。

## 后果

- 正面：恢复三个题集视图显示；符合懒加载模型。
- 负面：无。

## 提交记录

- commit-id：e707b3b
- 提交信息：`fix(learn): 懒加载详情后题集视图不显示 [ai-generated]`
