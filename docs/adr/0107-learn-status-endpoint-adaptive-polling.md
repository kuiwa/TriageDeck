# ADR-0107 识别进度轻量状态接口与自适应轮询（方案 A）

- 状态：已实施
- 日期：2026-12-21
- 影响：`LearnTaskController`、`LearnTaskService`、`LearnTaskStatusView`、`frontend/src/learn/api.ts`、`frontend/src/learn/LearnApp.tsx`

## 背景

任务识别（`ANALYZING`）时前端每 2 秒调用 `onReload`，实际请求完整 `GET /api/learn/tasks/{id}`（含全部图片、标注、统计），
payload 大且即使页面在后台也持续请求；教材解析任务同样每 1.5 秒轮询 `GET /api/learn/textbook-jobs/{id}`。
评估 SSE/长轮询/WebSocket 后，先采用改动最小、无需改动 nginx 的方案 A：轻量状态接口 + 自适应轮询。

## 决策

1. 新增 `GET /api/learn/tasks/{taskId}/status`（契约 #80）：只返回任务头字段
   `{ id, status, progress, errorMessage, updatedAt }`，不加载图片、标注与统计，仍校验任务所有权。
2. 前端抽取 `useAdaptivePolling`：页面可见时轮询，页面隐藏时暂停并在回到前台立即查一次；
   连续失败按 2 倍退避（上限 6 倍间隔）；回调返回 `false` 停止。
3. 任务识别：轮询 #80，用 `onTaskStatus` 把状态/进度写回任务列表，进入终态后再调用一次 `onReload` 拉取详情并刷新列表。
4. 教材解析任务轮询改用同一 hook（间隔 1.5 秒），仍使用现有 #57 详情接口（解析中草稿为 null，payload 轻量）。

## 契约/代码改动清单

- 后端：`LearnTaskStatusView`（新）、`LearnTaskService.taskStatus`、`LearnTaskController.status`
- 前端：`api.ts`（`TaskStatusView`、`learnApi.taskStatus`）、`LearnApp.tsx`（`useAdaptivePolling`、任务与教材任务轮询替换）
- 文档：`docs/02b-contract.md`（#80、#43）、`docs/api/openapi.yaml`、`frontend/src/shared/api/schema.d.ts`
- 测试：`LearnTaskServiceTest`（状态映射、非本人任务 404）

## 测试计划

- `./gradlew :learn:test --tests '*LearnTaskServiceTest*'`
- `python3 .github/skills/local-pipeline-test/scripts/run_master_pipeline_test.py`
- `cd frontend && npm run build`
- 验证：识别时网络面板请求为 `/api/learn/tasks/{id}/status`（体积约百字节），页面切后台后停止请求，切回立即更新进度，完成后拉一次详情。

## 后果

- 正面：轮询 payload 从完整详情降为几个字段；后台标签页不产生请求；失败自动退避。
- 负面：识别过程中列表与画布使用状态接口返回的 `status/progress`，图片 `analyzed` 等细节在完成后一次更新。

## 提交记录

- commit-id：f01ef51
- 提交信息：`perf(learn): 识别轮询改用轻量状态接口与自适应轮询 [ai-generated]`
