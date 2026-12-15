# ADR-0057 AI 标注删除转 DELETED 与任务学科信息编辑

- 状态：已实施（仓库侧）
- 日期：2026-12-15
- 影响：`:learn`、Flyway V13、前端学习中心、契约/OpenAPI/生成类型
- 依赖：ADR-0052（题目状态）、ADR-0056（TP/FN/FP 统计、任务 PATCH）

## 背景

- #92：FP 未统计「AI 标错后被用户手动删除」的标注；用户删除 AI 标注后直接物理删除，无法区分漏标/误标。
- #93：历史作业任务只显示标题/时间/图片数，看不到学科、年级、教材版本等，也不能修改这些信息。

## 决策

1. **删除软删除（#92）**
   - V13 放宽 `learn_annotation.status` 约束，新增 `DELETED`。
   - `DELETE .../annotations/{id}`：有 `auto_status`（AI 标注）时置 `status='DELETED'` 保留行；手工标注仍物理删除。
   - 统计口径不变：`autoStatus=WRONG && status!=WRONG` 即 FP，因此 `DELETED` 自动计入 FP。
   - 前端画布新增「只看删除」筛选、灰色框与图例；已删除标注可点「恢复为错题」重新置为 WRONG。
2. **任务信息查看与修改（#93）**
   - `LearnTaskView` 增加 `grade/subject/publisher/edition`；详情从任务 `gradeId`（为空回落生效年级）解析，缺失时为空串不报错。
   - `PATCH /api/learn/tasks/{taskId}` 请求扩展为 `LearnTaskUpdateRequest{title,gradeId,unitNo,unitLabel,examDate}`：
     仅传 title 时保持旧改名行为（保留单元/日期/年级）；传其他字段时按提交值更新，`unitNo=null` 表示未知。
   - 前端历史列表显示学科/年级/教材版本；详情显示任务信息行，并提供「编辑信息」表单（名称、教材/学科、单元、做题日期）。

## 契约/代码清单

`app/src/main/resources/db/migration/V13__learn_annotation_deleted_status.sql`、
`LearnTaskRepository`（`markAnnotationDeleted`、`updateTaskMeta`）、`LearnTaskService`（`update`、软删除、详情学科字段）、
`LearnTaskController`、`LearnTaskUpdateRequest`、`LearnTaskView`、`AnnotationStatuses`、
`AnnotationCanvas.tsx`、`LearnApp.tsx`、`api.ts`、`learn.css`、
`docs/02b-contract.md`、`docs/api/openapi.yaml`、`schema.d.ts`、`docs/db/schema-v1.md`、`docs/traceability.md`。

## 测试计划

- `LearnTaskStatsTest#should_count_deleted_ai_annotation_as_fp`。
- `./gradlew :learn:test`、`npm run typecheck`、`npm run build`。

## 替代方案

- 删除时物理删除并额外记一条 FP 记录：需新表且与标注生命周期脱节，改为同表软删除。
- 点击历史任务弹模态框：改为详情内展示信息行 + 编辑表单，复用现有单元/教材选择逻辑。

## 后果

- 正面：FP 能统计用户手动删除的 AI 误标；可查看/修改任务学科与单元信息；历史任务信息更完整。
- 负面：AI 标注删除后仍保留数据行（后续可加清理策略）；任务改教材/单元后已有标注章节不会自动重算，新总结/新增标注按新范围。

## 提交记录

- commit-id：e04c59aa5b7e0f73a6bbdb45485e62149b1065ab（PR #99，合并提交）
- 提交信息：`T92-93(learn): AI 标注删除转 DELETED 与任务学科信息编辑`
