# ADR-0112 退出作业详情后继续刷新识别进度

- 状态：已实施
- 日期：2026-12-21
- 影响：`frontend/src/learn/LearnApp.tsx`（`TasksPanel` 轮询逻辑）

## 背景

识别轮询（ADR-0107）只在 `props.activeTask?.status === "ANALYZING"` 时启用。点击「关闭」退出作业详情后 `activeTask` 为空，
轮询立即停止：任务卡片上的进度条停在退出时的进度，识别完成后卡片状态与错题数也不会自动更新。

## 决策

轮询条件改为「`props.tasks` 中存在 `status === "ANALYZING"` 的作业」，与详情抽屉是否打开无关：
每次 tick 对所有识别中的作业调用轻量状态接口 `GET /api/learn/tasks/{id}/status`，回写 `status/progress/errorMessage`；
任一作业离开 `ANALYZING` 后调用 `onReload(childId, taskId)` 拉取该作业详情并刷新列表（更新错题数等），
全部结束则停止轮询。单次全部失败时抛出错误让 `useAdaptivePolling` 做退避。

## 契约/代码改动清单

- `frontend/src/learn/LearnApp.tsx`：`useAdaptivePolling` 的启用条件与回调改为遍历列表中的 `ANALYZING` 任务

## 测试计划

- `cd frontend && npm run build`
- 手动验证：识别中途关闭作业详情，作业卡片进度条持续更新；识别完成后卡片状态变为「已标注」且错题数更新；
  识别中途切到其它学生/学科时对应列表中的识别任务同样更新。

## 后果

- 正面：进度条与完成后的卡片状态在列表页也实时刷新；支持同一列表多个任务同时识别。
- 负面：退出详情后仍每 2 秒发起轻量请求直到识别结束（页面隐藏时仍会暂停）。

## 提交记录

- commit-id：0cc1da3
- 提交信息：`fix(learn): 退出作业详情后继续刷新识别进度 [ai-generated]`
