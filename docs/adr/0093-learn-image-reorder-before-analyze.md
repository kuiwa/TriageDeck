# ADR-0093 学习中心：识别前拖动图片页码调整顺序

- 状态：已实施
- 日期：2026-12-18
- 影响：`learn` 模块任务图片接口与前端标注画布页码 tabs
- 依据：任务 #172（enhance）

## 背景

上传/拍照后页码顺序经常与试卷真实顺序不一致，整任务识别按 `learn_task_image.ordinal` 顺序执行，
顺序错误会导致题目、答案、跨页组合错乱。需要识别前允许拖动页码调整顺序，且桌面鼠标与移动触屏都易操作。

## 决策

1. **后端接口**：新增 `PATCH /api/learn/tasks/{taskId}/images/order`（权限 `learn:write`），请求 `{imageIds:[...]}`。
   - 仅当任务状态为 `PENDING`/`FAILED` 且没有任何图片已识别时允许，否则 409；`ANALYZING` 拒绝；
   - 请求必须恰好包含该任务全部图片且不重复，否则 400；
   - 事务内先偏移 ordinal 再写 1..N，避免唯一索引 `(task_id, ordinal)` 冲突；返回任务视图。
   - 识别流程（整任务/单页）继续按 `ordinal` 顺序执行，不额外改动。
2. **前端**：`AnnotationCanvas` 页码 tabs 在未识别任务上支持 pointer 拖动排序（兼容鼠标/触屏，`touch-action: none`），
   显示「拖动页码调整识别顺序」提示；拖放后调用新接口并按新位置切换当前页；已识别/识别中任务不启用拖动，
   点击仍为切换/显示隐藏页。
3. 契约/OpenAPI/schema 同步 #78。

## 契约/代码改动清单

- 后端：`LearnImageOrderRequest`（新）、`LearnTaskRepository.updateImageOrdinal`（新）、`LearnTaskService.reorderImages`（新）、
  `LearnTaskController`（#78）
- 前端：`api.ts`（`reorderImages`）、`AnnotationCanvas.tsx`（页码指针拖动排序）、`learn.css`
- 文档：`docs/02b-contract.md`（#78）、`docs/api/openapi.yaml`、`frontend/src/shared/api/schema.d.ts`、`docs/plan/learn-exam-restore.md`
- 测试：后端编译与全量 `:learn:test`；前端 `npm run build`

## 测试计划

- `python3 .github/skills/local-pipeline-test/scripts/run_master_pipeline_test.py`
- `cd frontend && npm run build`
- 手工：未识别任务拖动页码后刷新顺序保持；识别顺序与页序一致；已识别/分析中不可拖动。

## 替代方案

- 上传时排序：无法处理已有任务重排，拒绝。
- 识别后再重排文档：会打乱已生成结构化文档与标注绑定，拒绝。

## 后果

- 正面：识别前可纠正是试卷页序，跨页组合/听力材料顺序更准确；桌面与触屏均可用。
- 负面：已识别任务不支持重排（需重新上传/复制任务）；被截断或识别失败的页仍允许调整。

## 提交记录

- commit-id：（待回填）
- 提交信息：`T172(learn): 识别前拖动图片页码排序`
