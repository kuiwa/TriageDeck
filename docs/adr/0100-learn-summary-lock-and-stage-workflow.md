# ADR-0100 学习中心：总结锁定标注与阶段汇总批总结流程

- 状态：已实施
- 日期：2026-12-19
- 影响：`learn` 标注/图片写接口、单任务总结接口、阶段汇总服务、前端标注画布/作业详情/阶段汇总弹窗
- 依据：用户讨论（阶段汇总依赖单份作业总结、生成后锁定、可撤销）

## 背景

- 单份总结基于该作业的错题标注生成，若生成后仍可修改标注，总结与数据不一致。
- 阶段汇总原先直接聚合标注重算，与单份总结关系割裂；用户希望阶段汇总基于单份作业总结，弹窗列出档案下全部非废弃作业，未识别不可选、已识别未总结可选并先批量生成总结、已总结可选。
- 需要提供撤销总结入口，避免误生成/降级后无法再编辑。

## 决策

1. **生成总结即锁定**：任务为 `SUMMARIZED` 时，标注新增/修改/删除/重新识别/题目修改/合并/排序、图片上传与单页识别等写操作返回 `409 summary already generated`；前端标注画布锁定（「已锁定」按钮与提示）。
2. **撤销总结**：新增 `DELETE /api/learn/tasks/{taskId}/summary`（#48b）：删除 `learn_summary` 并把任务状态回退 `ANALYZED`；作业详情总结区提供「撤销总结」按钮（二次确认）后恢复可编辑。
3. **阶段汇总弹窗分类**：列出该档案/学科下全部非废弃作业：
   - 未识别（非 `ANALYZED/SUMMARIZED`）：禁用不可选；
   - 已识别未总结：可选，确认后先生成单份总结；
   - 已总结：可选；支持时间窗口自动选中区间内已识别作业。
4. **时间窗口按做题时间过滤**：后端 `findTasksByExamDateBetween` 使用 `exam_date`（缺失回退创建时间）过滤；作业卡片时间显示做题时间；弹窗填写时间窗口后过滤列表并默认勾选窗口内已识别作业。
5. **批量总结 + 阶段汇总**：前端按顺序为已识别未总结的作业调用 `POST /summary`（显示进度），后端 `LearnStageReportService.generate` 也会为缺少总结的任务补生成，保证阶段汇总总是基于单份总结；完成后刷新任务详情与阶段汇总列表，批量生成的总结在作业详情同样可见（同一 `learn_summary` 记录）。
5. **不改表结构**，仅新增接口与服务方法；`learn_summary` 仍按 `task_id` 一行。

## 契约/代码改动清单

- 后端：`LearnTaskService.requireEditable`（写接口锁定）、`LearnSummaryService.undo`、`LearnSummaryController`（DELETE）、
  `LearnSummaryRepository.deleteSummary`、`LearnStageReportService`（补生成缺失总结）
- 前端：`api.ts`（`deleteSummary`）、`AnnotationCanvas.tsx`（`locked` 锁定）、`LearnApp.tsx`（撤销总结按钮、
  阶段汇总弹窗分类与批量总结进度、onGenerated 刷新）
- 文档：`docs/02b-contract.md`（#47/#48b/#49）、`docs/api/openapi.yaml`、`frontend/src/shared/api/schema.d.ts`

## 测试计划

- `./gradlew :learn:test`
- `python3 .github/skills/local-pipeline-test/scripts/run_master_pipeline_test.py`
- `cd frontend && npm run build`
- 本地确认：生成总结后标注不可编辑/撤销后可编辑；阶段汇总弹窗分类与批总结进度；作业详情可查看批总结。

## 后果

- 正面：阶段汇总数据基础统一为单份总结；生成后数据稳定一致；可撤销解锁。
- 负面：修改已总结作业需先撤销总结；批量总结会增加模型调用次数/耗时。

## 提交记录

- commit-id：（待回填）
- 提交信息：`T20261219(learn): 总结锁定标注与阶段汇总批总结流程`
