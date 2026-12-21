# ADR-0119 作业详情显示识别时使用的提示词快照，移除备注/专用提示词按钮

- 状态：已实施
- 日期：2026-12-21
- 影响：迁移 V24、`LearnTaskRepository`、`LearnTaskView`、`LearnTaskService`、`LearnAnalysisService`、`frontend/src/learn/LearnApp.tsx`、`frontend/src/learn/api.ts`、契约 #38、OpenAPI

## 背景

管理员调试识别效果时，希望在作业详情中直接看到**本次识别实际使用的提示词**（来自设置页当前生效预设，
或有作业专用提示词时优先专用）；提示词统一在设置页「一处设置」，详情页「多处可浏览」。
同时详情页不再需要「备注」「专用提示词」两个手工记录按钮。

## 决策

1. 迁移 `V24__learn_task_prompt_used.sql`：`learn_upload_task.recognize_prompt_used varchar(1000) not null default ''`。
2. 识别开始时（`startAnalysis` / `startImageAnalysis`）用 `LearnAnalysisService.effectivePromptFor(task.recognizePromptExtra())`
   计算实际生效提示词（专用优先，否则读取设置页当前生效预设）并写入 `recognize_prompt_used`；
   因为后续设置页预设可能变化，快照保证详情展示的是识别当时使用的提示词。
3. `LearnTaskView` 增加 `recognizePromptUsed`。
4. 前端作业详情：
   - 原备注展示位置改为显示「识别提示词：<快照内容>」，仅 `learn:configure` 权限可见；未识别（无快照且 `analysisCount=0`）不显示；
     已识别但当时未设置提示词时显示「（未使用提示词）」；
   - 移除「更多操作」中的「备注」与「专用提示词」按钮，以及对应弹窗；此前备注非空时显示备注、为空显示专用提示词的逻辑一并移除。
   - 后端备注/作业专用提示词接口保留（兼容历史数据与 API 调用），不再有前端入口。

## 契约/代码改动清单

- 后端：迁移 V24、`LearnTaskRepository`（列映射、`updateRecognizePromptUsed`）、`LearnTaskView.recognizePromptUsed`、`LearnTaskService.startAnalysis/startImageAnalysis/detail`、`LearnAnalysisService.effectivePromptFor`
- 前端：`api.ts`（`Task.recognizePromptUsed`）、`LearnApp.tsx`（展示提示词快照、移除按钮与弹窗及状态）
- 文档：`docs/02b-contract.md` #38、`docs/api/openapi.yaml`、`frontend/src/shared/api/schema.d.ts`
- 测试：`LearnTaskServiceTest` 新增 `effectivePromptFor` 专用优先/回退全局用例

## 测试计划

- `./gradlew :learn:test --tests '*LearnTaskServiceTest*'`
- `python3 .github/skills/local-pipeline-test/scripts/run_master_pipeline_test.py`
- `cd frontend && npm run build`
- 手动验证：管理员识别后在详情看到识别提示词；切换到其它提示词预设并保存后，该旧作业仍显示当时快照；未识别作业不显示；普通用户不可见；更多操作中不再有备注/专用提示词按钮。

## 后果

- 正面：识别所用提示词可追溯（快照不随后续设置变化）；详情界面更简洁。
- 负面：备注与作业专用提示词的设置入口取消（接口仍在）；如后续需要恢复入口可重新加回。

## 提交记录

- commit-id：ae2cbb8
- 提交信息：`feat(learn): 作业详情展示识别提示词快照并移除备注/专用提示词按钮 [ai-generated]`
