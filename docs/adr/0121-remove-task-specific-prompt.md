# ADR-0121 移除作业专用提示词数据，统一使用全局提示词

- 状态：已实施
- 日期：2026-12-21
- 影响：迁移 V25、`LearnTaskRepository`、`LearnTaskView`、`LearnTaskService`、`LearnTaskController`、`LearnAnalysisService`、`frontend/src/learn/LearnApp.tsx`、`frontend/src/learn/api.ts`、契约 #38、OpenAPI

## 背景

前几轮为调试引入了作业专用提示词（`learn_upload_task.recognize_prompt_extra`，ADR-0117），并支持复制作业时复制它。
现在改为「一处设置、多处可浏览」：提示词只在设置页维护（多条预设 + 生效项），作业详情只展示识别时实际使用的提示词快照（ADR-0119）。
发现部分复制出来的任务仍带着旧的专用提示词，导致识别继续覆盖全局提示词。

## 决策

1. 迁移 `V25__clear_task_recognize_prompt.sql`：把历史任务上的 `recognize_prompt_extra` 与其对应的 `recognize_prompt_used` 清空
   （列保留但不再使用，避免不必要 DROP COLUMN）。
2. 后端移除作业专用提示词：
   - `LearnTaskView` 去掉 `recognizePromptExtra`；`TaskRow` 不再映射该列；
   - 删除 `PUT /api/learn/tasks/{taskId}/recognize-prompt`（原契约 #82）、`LearnTaskPromptRequest`、`LearnTaskService.updateRecognizePrompt`；
   - `LearnTaskService.copy` 不再复制提示词；
   - `LearnAnalysisService` 识别与快照统一取 `settingService.recognizePromptExtra()`（设置页当前生效预设），不再优先读取任务值。
3. 前端移除 `Task.recognizePromptExtra` 与 `learnApi.updateTaskPrompt`；详情页继续显示 `recognizePromptUsed` 快照（仅 `learn:configure`，未识别不显示）。
4. 契约 #38 与 OpenAPI 同步移除专用提示词字段与接口；历史 ADR-0117/0119 保留作记录。

## 契约/代码改动清单

- 后端：迁移 V25、`LearnTaskRepository`（TaskRow/删除 updateRecognizePrompt、findRecognizePromptExtra）、`LearnTaskView`、`LearnTaskService`、`LearnTaskController`、`LearnAnalysisService`
- 前端：`api.ts`、`LearnApp.tsx`（summaryToTask 不再带字段）
- 文档：`docs/02b-contract.md` #38/#43/#74、`docs/api/openapi.yaml`、`frontend/src/shared/api/schema.d.ts`
- 测试：`LearnTaskServiceTest` 更新 `effectivePromptFor()` 断言，移除专用提示词接口相关用例

## 测试计划

- `./gradlew :learn:test --tests '*LearnTaskServiceTest*' --tests '*LearnSettingServiceTest*'`
- `python3 .github/skills/local-pipeline-test/scripts/run_master_pipeline_test.py`
- `cd frontend && npm run build`
- 手动验证：复制作业不再带专用提示词；识别使用设置页生效预设；详情「识别提示词」显示本次快照；历史任务上的旧专用提示词不再生效。

## 后果

- 正面：提示词只有一个来源（设置页生效预设），复制任务不会继承旧 prompt；详情仍可用快照追溯。
- 负面：旧的作业专用提示词 API 与字段被移除（前端已不再使用）；`recognize_prompt_extra` 列保留为空列。

## 提交记录

- commit-id：61ec8a6
- 提交信息：`refactor(learn): 移除作业专用提示词，统一使用全局提示词 [ai-generated]`
