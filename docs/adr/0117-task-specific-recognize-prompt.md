# ADR-0117 作业专用识别提示词（管理员可见，覆盖全局）

- 状态：已实施
- 日期：2026-12-21
- 影响：迁移 V23、`LearnTaskRepository`、`LearnTaskView`、`LearnTaskService`、`LearnTaskController`、`LearnAnalysisService`、`frontend/src/learn/LearnApp.tsx`、`frontend/src/learn/api.ts`、契约 #38/#43/#74/#82、OpenAPI

## 背景

管理员调试错题识别效果时，需要针对单个作业反复调整提示词，而不影响其它作业/全局设置；识别开始后提示词应锁定以防结果不可复现。

## 决策

1. 迁移 `V23__learn_task_recognize_prompt.sql`：`learn_upload_task.recognize_prompt_extra varchar(1000) not null default ''`。
2. 接口 `PUT /api/learn/tasks/{taskId}/recognize-prompt`（契约 #82，权限 `learn:configure`，与设置页一致）：
   请求体 `{ "recognizePromptExtra": "…" }`，≤1000 字，空串清空；已识别（`analysisCount > 0` 或状态 `ANALYZING/ANALYZED/SUMMARIZED`）返回 409。
   `LearnTaskView` 增加 `recognizePromptExtra` 用于回显。
3. 识别时 `LearnAnalysisService` 读取任务提示词，非空则覆盖全局 `recognize_prompt_extra`，否则回退全局设置（`pickExtraPrompt`）。
4. 复制任务（`LearnTaskService.copy`）一并复制专用提示词。
5. 前端作业详情「更多操作」新增「专用提示词」按钮：**所有人可见可查看**（`LearnTaskView.recognizePromptExtra` 为 `learn:read` 字段）；
   仅 `canConfigure` 且未识别的作业可编辑保存（弹窗可编辑，留空使用全局提示词）；其它情况弹窗只读展示提示词与原因。
6. 作业详情标题下方：备注非空时显示备注；备注为空时默认显示专用提示词（带「专用提示词：」前缀）。

## 契约/代码改动清单

- 后端：迁移 V23、`LearnTaskPromptRequest`、`LearnTaskRepository`（列映射、`updateRecognizePrompt`、`findRecognizePromptExtra`）、`LearnTaskService.updateRecognizePrompt`/`copy`、`LearnTaskController.updateRecognizePrompt`、`LearnAnalysisService.pickExtraPrompt`/`withExtraPrompt`
- 前端：`api.ts`（`Task.recognizePromptExtra`、`updateTaskPrompt`）、`LearnApp.tsx`（`canConfigure` 传参、按钮始终可见、弹窗按权限/识别状态切换只读或编辑）
- 文档：`docs/02b-contract.md`（#82、#43、#74、#38 示例）、`docs/api/openapi.yaml`、`frontend/src/shared/api/schema.d.ts`
- 测试：`LearnTaskServiceTest` 新增已识别 409、超长 400、专用优先于全局 3 个用例

## 测试计划

- `./gradlew :learn:test --tests '*LearnTaskServiceTest*'`
- `python3 .github/skills/local-pipeline-test/scripts/run_master_pipeline_test.py`
- `cd frontend && npm run build`
- 手动验证：管理员在未识别作业详情点击「专用提示词」保存后回显，识别后按钮禁用且接口 409；复制作业后副本保留该提示词；普通用户看不到按钮且接口 403。

## 后果

- 正面：可按作业调试提示词并复现；不影响全局设置。
- 负面：作业表再加一列；已识别作业如需改提示词只能复制任务重新识别。

## 提交记录

- commit-id：44040d4
- 提交信息：`feat(learn): 作业专用识别提示词（管理员可见、识别后锁定、复制带走） [ai-generated]`
