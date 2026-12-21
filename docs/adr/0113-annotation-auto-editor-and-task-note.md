# ADR-0113 新增标注后自动打开编辑框与作业备注

- 状态：已实施
- 日期：2026-12-21
- 影响：`frontend/src/learn/components/AnnotationCanvas.tsx`、`frontend/src/learn/LearnApp.tsx`、`frontend/src/learn/api.ts`、`LearnTaskService`、`LearnTaskRepository`、`LearnTaskController`、`LearnTaskView`、迁移 V22

## 背景

1. 图片页「新增标注」拖拽画出框后，标注框出现但编辑框不弹出。`formOpen` 依赖 `!isDrawing`，拖动中 `formRef` 还不存在，
   定位 `useLayoutEffect` 提前返回且依赖数组缺少 `formOpen`；拖动结束 `isDrawing=false` 后 effect 不会重跑，`popoverPos` 一直为 null，编辑框保持 `visibility: hidden`。
2. 作业详情「更多操作」需要一个「备注」入口，输入文字信息并持久保存，便于记录本次作业情况。

## 决策

1. `AnnotationCanvas` 的编辑框定位 `useLayoutEffect` 依赖补充 `formOpen`；`onPointerUp` 用抬起坐标计算最终框尺寸，避免 pointermove 状态未提交造成误判/丢框。
2. 新增迁移 `V22__learn_task_note.sql`：`learn_upload_task.note varchar(2000) not null default ''`；
   `LearnTaskView` 增加 `note`；新增 `PUT /api/learn/tasks/{taskId}/note`（契约 #81，权限 `learn:write`，≤2000 字，空串清空），
   只更新备注并返回最新详情，不影响任务状态与标注。
3. 前端「更多操作」卡片新增「备注」按钮，打开弹窗编辑并保存；详情标题下方展示备注（`white-space: pre-wrap`）。

## 契约/代码改动清单

- 后端：迁移 V22、`LearnTaskNoteRequest`、`LearnTaskRepository.updateNote`/`TaskRow.note`、`LearnTaskService.updateNote`、`LearnTaskController.updateNote`、`LearnTaskView.note`
- 前端：`api.ts`（`Task.note`、`updateTaskNote`）、`LearnApp.tsx`（备注按钮/弹窗/展示）、`learn.css`（`.learn-task-note`）、`AnnotationCanvas.tsx`（自动打开编辑框）
- 文档：`docs/02b-contract.md`（#81、#38 示例）、`docs/api/openapi.yaml`、`frontend/src/shared/api/schema.d.ts`
- 测试：`LearnTaskServiceTest` 补充备注超长校验

## 测试计划

- `./gradlew :learn:test --tests '*LearnTaskServiceTest*'`
- `python3 .github/skills/local-pipeline-test/scripts/run_master_pipeline_test.py`
- `cd frontend && npm run build`
- 手动验证：新增标注拖拽出框后自动弹出编辑框且位置贴近框体；保存后作业详情显示备注，「备注」按钮再次打开可回显与清空。

## 后果

- 正面：新增标注流程连贯，不再需要手动再点；作业支持记录备注且跨设备持久化。
- 负面：作业表增加一列；详情响应多一个字符串字段（体积可忽略）。

## 提交记录

- commit-id：d61c3c7
- 提交信息：`fix(learn): 新增标注后自动打开编辑框并支持作业备注 [ai-generated]`
