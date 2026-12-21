# ADR-0115 作业详情删除图片（未总结前）并清理对应错题/全题与试卷内容

- 状态：已实施
- 日期：2026-12-21
- 影响：`LearnTaskService.deleteImage`、`frontend/src/learn/components/AnnotationCanvas.tsx`、`frontend/src/learn/api.ts`、`frontend/src/learn/LearnApp.tsx`、契约 #42、OpenAPI

## 背景

作业详情原先没有删除单张图片的入口；后端虽有 `DELETE /api/learn/tasks/{taskId}/images/{imageId}`，但
1. 没有校验已生成总结的锁定状态（`SUMMARIZED` 也能删）；
2. 删除后固定把任务置回 `PENDING`，已识别任务删除一页后其它页的识别结果丢失状态语义；
3. 删除中间页后剩余图片序号不连续，后续上传用 `size()+1` 会与已有 `ordinal` 冲突（唯一索引 `(task_id, ordinal)`）。

## 决策

1. 后端 `deleteImage`：
   - 未总结前允许，`SUMMARIZED` 返回 409、识别中 `ANALYZING` 返回 409；
   - 删除该页图片、该页标注（错题/全题，外键 `learn_annotation.image_id ON DELETE CASCADE`）、
     结构化试卷内容与配图资产（`learn_exam_document`/`learn_exam_asset` 级联 + 磁盘资产清理）；
   - 剩余图片按原顺序重排为 1..n（先偏移再回写，避免唯一索引冲突）；
   - 若任务此前为 `ANALYZED` 且仍有图片，保持 `ANALYZED`（进度 100，保留原提示）；否则回到 `PENDING`。
2. 前端：`AnnotationCanvas`「更多操作」卡片新增「删除当前图片」按钮（已总结/识别中禁用，确认弹窗提示会同时删除该页错题、全题与试卷内容）；
   删除后清理选中/编辑状态并刷新详情；`TasksPanel` 的试卷文档加载 effect 依赖补充 `activeTask.updatedAt`，删除图片后自动刷新错题集/全题集/完整试卷；
   图片页 `imageIndex` 越界时自动回落到最后一页。

## 契约/代码改动清单

- 后端：`LearnTaskService.deleteImage`
- 前端：`api.ts`（`deleteImage`）、`AnnotationCanvas.tsx`（按钮与状态重置、页索引回落）、`LearnApp.tsx`（文档 effect 依赖）
- 文档：`docs/02b-contract.md` #42、`docs/api/openapi.yaml`、`frontend/src/shared/api/schema.d.ts`
- 测试：`LearnTaskServiceTest` 新增已总结/识别中 409、已识别保持状态并清理资产、删最后一张回到 PENDING 共 4 个用例

## 测试计划

- `./gradlew :learn:test --tests '*LearnTaskServiceTest*'`
- `python3 .github/skills/local-pipeline-test/scripts/run_master_pipeline_test.py`
- `cd frontend && npm run build`
- 手动验证：未总结作业可删除当前页图片，错题集/全题集/完整试卷中该页内容消失、页序连续；已总结按钮禁用且接口 409。

## 后果

- 正面：可删掉误传或质量差的页面，相关识别结果与试卷内容同步清理，不留下孤立数据。
- 负面：删除不可恢复；删除后剩余页序号会重新编号（页面标签序号可能变化）。

## 提交记录

- commit-id：92cf8d6
- 提交信息：`feat(learn): 作业详情支持删除图片并清理对应识别结果与试卷内容 [ai-generated]`
