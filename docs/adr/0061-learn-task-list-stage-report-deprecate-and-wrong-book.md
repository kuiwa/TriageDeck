# ADR-0061 任务编辑同步、阶段汇总保存展示、任务废弃与可打印错题集

- 状态：已实施（仓库侧）
- 日期：2026-12-15
- 影响：`:learn`（`LearnTaskService`、`LearnTaskController`、`LearnStageReportService`、`LearnTaskRepository`、`LearnSummaryRepository`、API/契约/OpenAPI）、
  前端学习中心（`LearnApp.tsx`、`AnnotationCanvas.tsx`、`api.ts`、`learn.css`）、数据库 `V14`
- 依赖：ADR-0056（任务编辑/复制）、ADR-0057（删除标记、任务信息）、ADR-0058（阶段汇总标签页、详情布局）

## 背景

- #98：任务信息（做题日期等）编辑后只在右侧详情变化，左侧历史列表仍显示旧值/创建日期。
- #99：阶段汇总只勾选作业、不填时间窗口时按钮禁用。
- #100：阶段汇总结果已落库，但接口/前端未展示时间窗口与关联作业，历史结果无法回看。
- #101：希望将 OCR 题目逐题保存并生成错题集，评估打印空白错题集用于复习。
- #102：公告的详情布局（图片区移到底部、总结上方 + 隐藏图片按钮）回归。
- #103：查看模式下「编辑标注」按钮前的提示文案多余。
- #104：需要废弃任务标记：不删数据、列表置底灰显、不进入阶段汇总。
- #105：历史作业列表需要关键字过滤，并且不再显示学科/年级/出版社/版本。

## 决策

1. **任务废弃（#104）**
   - `V14__learn_task_deprecated.sql` 给 `learn_upload_task` 增加 `deprecated boolean not null default false`。
   - `TaskRow`/`LearnTaskView` 增加 `deprecated`；`findPage` 按 `deprecated ASC, created_at DESC, id DESC` 排序。
   - 新增 `POST /api/learn/tasks/{taskId}/deprecate?deprecated=true|false`（`learn:write`），只改标记；
     前端提供「废弃任务 / 恢复任务」按钮，废弃任务灰显并排到列表底部。
   - 阶段汇总候选任务（显式勾选与时间窗口查询两条路径）都过滤 `deprecated=true`。
2. **阶段汇总（#99/#100）**
   - `LearnStageReportRequest.from/to` 改为可空：仅传 `taskIds` 时缺失端按所选任务 `examDate`（缺失回退
     `createdAt` 的业务日期）推导最小/最大日期；不传任务时仍要求完整窗口。仍保留 `from ≤ to` 与 ≤366 天校验。
   - `LearnStageReportView` 增加 `tasks: [{id,title,examDate}]`，由 `learn_stage_report_task` 关联查询填充；
     报告本身与任务关联此前已持久化，本次补齐读取展示。
   - 前端阶段汇总页加载历史报告列表，展示时间窗口、包含作业与 Markdown 结果；仅勾选作业即可点「生成阶段汇总」。
3. **任务编辑同步与历史列表（#98/#105）**
   - 任务编辑/改名后刷新时带 `taskId`，同步更新左侧对象；列表显示 `examDate`（做题日期）而不是只显示 `createdAt`。
   - 历史作业增加关键字过滤（标题、做题日期、单元、状态、废弃标记，不区分大小写）；
     列表项移除学科/年级/出版社/版本，仅保留标题、状态、做题日期、创建时间、图片/标注数量。
4. **详情布局与提示（#102/#103）**
   - `AnnotationCanvas` 把图片视口移动到标注列表之后（整个详情仍位于总结上方），保留「隐藏图片/显示图片」按钮。
   - 删除查看模式下「编辑标注」按钮前的提示文案。
5. **错题集（#101）**
   - 现状：OCR 题块已逐题写入 `learn_annotation`（`stem`/坐标/题型/状态/章节关联），无需新增题目表；
     本次新增任务级「错题集」面板：按图片顺序 + 坐标顺序列出 `status=WRONG` 的题目题干（缺失回退 `label`）、
     题型与章节，并留空白作答区；提供「打印错题集」按钮与 `@media print` 样式（仅打印错题集）。
   - 跨任务错题本聚合/去重与图片裁剪打印留待后续样本明确后再评估。

## 契约/代码改动清单

- 迁移：`app/src/main/resources/db/migration/V14__learn_task_deprecated.sql`
- 后端：`LearnTaskRepository`、`LearnTaskService`、`LearnTaskController`、`LearnTaskView`、
  `LearnStageReportService`、`LearnStageReportRequest`、`LearnStageReportView`、新增 `LearnStageReportTaskView`、`LearnSummaryRepository`
- 测试：`LearnTaskServiceTest`、`LearnStageReportServiceTest`、`LearnSqlIT`
- 前端：`frontend/src/learn/api.ts`、`LearnApp.tsx`、`components/AnnotationCanvas.tsx`、`learn.css`
- 契约与生成物：`docs/02b-contract.md`、`docs/api/openapi.yaml`、`frontend/src/shared/api/schema.d.ts`、`docs/traceability.md`

## 测试计划

- `LearnStageReportServiceTest`：缺失窗口按所选任务日期推导、单端保留、跨度上限校验。
- `LearnSqlIT`：废弃标记读写与排序置底；阶段汇总查询返回关联任务。
- `./gradlew :learn:test`、`cd frontend && npm run typecheck && npm run build`。

## 替代方案

- 阶段汇总只选作业时前端拼接当天日期：会得到与作业无关的窗口，且历史报告展示不准确，不采用。
- 废弃任务直接删除：会丢失错题与总结数据且无法恢复，不采用。
- 为错题集新建题目表：现有 `learn_annotation` 已包含逐题题干/坐标/状态，新建表会重复维护，不采用。

## 后果

- 正面：列表与详情一致；阶段汇总支持只选作业并保留可回看历史；废弃任务可逆且不影响汇总；错题集可直接打印。
- 负面：`V14` 需随部署执行；阶段汇总读取增加按报告查询关联任务（小分页 N+1，可接受）。

## 提交记录

- commit-id：9849e51d5514edc765a2b384ae58ea06e4de3723（PR #104）
- 提交信息：`T98-105(learn): 列表同步、阶段汇总保存展示、废弃任务与错题集`
