# ADR-0058 错题关键词关联、总结编号、详情布局与阶段汇总标签页

- 状态：已实施（仓库侧）
- 日期：2026-12-15
- 影响：`:learn`（`LearnTextbookRepository`、`LearnRetrievalService`、`LearnTaskService`、`LearnTaskController`、`LearnSummaryService`）、
  前端学习中心（`LearnApp`、`AnnotationCanvas`、`api.ts`、`learn.css`）、契约/OpenAPI/生成类型
- 依赖：ADR-0056（自动关联、TP/FN/FP）、ADR-0057（任务信息编辑）

## 背景

- #95：生产库最近 4 个任务的 WRONG 标注 `chapter_id/knowledge_point_id` 全为 NULL。实测题干对教材切片的
  `pg_trgm similarity` 最高 0.052（普遍 0.005–0.05），低于 `recall-min-score=0.15`；教材正文不是试题，
  整句相似度天然很低。另发现 `英语Unit1` 任务绑定的 `grade_id` 是语文档案，导致查询走语文教材（也解释 #84 总结串学科）。
- #94：总结「知识点定位」需要每项以错题编号开头，后面跟知识点。
- #96：选中作业后右侧栏过长/杂乱，需要聚合；图片放到最下方（总结上方）并支持隐藏；任务名双击编辑；
  阶段汇总独立成标签页。

## 决策

### 1. 关键词召回（#95）
- `LearnTextbookRepository` 新增 `recallByKeywords`（限定教材+单元 / 跨教材 subject+grade 两个重载）：
  对章节路径/标题/知识点名/切片正文做 `ILIKE '%关键词%'` 命中加权（路径/知识点 1.5–2.0，正文按关键词长度 1.0–1.25），
  加 `similarity` 兜底，全部参数化。
- `LearnRetrievalService.extractKeywords` 从 label/stem 提取中英文关键词（去题号与常见题干停用词，中文先保留整段（≤12 字）再生成 2–4 字片段、英文≥3 单词，label 最多 10 个、stem 最多 24 个、合计最多 24 个）。
  - 补充（2026-12-15）：初版按长到短生成且被上限截断，`古诗文名句默写` 丢失了 `古诗` 等短词导致召回不足；改为整段优先 + 短片段优先，并补单测断言。
- `locate` 顺序：任务教材+单元关键词 → 任务教材关键词 → 学科/年级关键词 → 任务教材+单元相似度 → 任务教材相似度 → 学科/年级相似度；关键词命中分数 ≥1.0 即采用。
- 新增 `POST /api/learn/tasks/{taskId}/reassociate`：重新关联未挂章节的 WRONG 标注；修改任务 `gradeId/unitNo/unitLabel` 后自动执行一次；
  前端「重新关联教材」按钮。
- 运维提示：`英语Unit1` 等历史任务需在「编辑信息」把教材/学科改为英语并设置单元，然后点击「重新关联教材」。

### 2. 总结编号（#94）
- `LearnSummaryService` 提示词要求「知识点定位」每行 `- 错题 1、2：章节路径 / 知识点（N 处） · 第 X–Y 页`；
- 模板降级按章节路径+知识点分组，前缀列出对应错题编号；未关联的错题单独列编号；无章节但有候选时保留相似度兜底并带编号。

### 3. 详情布局与阶段汇总（#96）
- 顶栏新增「阶段汇总」标签页，阶段汇总卡片抽成 `StageReportPanel` 移出任务页。
- 右侧详情：标题双击行内编辑、失焦/Enter 保存（去掉改名按钮）；信息行聚合学科/年级/教材/单元/做题日期与「编辑信息」「重新关联教材」；
  操作按钮紧凑排列；统计/提示聚合；`AnnotationCanvas` 位于控制区之后、总结之上。
- `AnnotationCanvas` 工具栏新增「隐藏图片/显示图片」，隐藏时仅隐藏图片视口，标注列表与编辑表单仍可用。

## 契约/代码清单

`LearnTextbookRepository`、`LearnRetrievalService`、`LearnTaskRepository`、`LearnTaskService`、`LearnTaskController`、
`LearnSummaryService`、`LearnRetrievalServiceTest`、`LearnSummaryServiceTest`、`LearnApp.tsx`、`AnnotationCanvas.tsx`、`api.ts`、`learn.css`、
`docs/02b-contract.md`、`docs/api/openapi.yaml`、`schema.d.ts`、`docs/traceability.md`。

## 测试计划

- `LearnRetrievalServiceTest`：关键词提取、关键词召回优先于相似度。
- `LearnSummaryServiceTest`：知识点定位带错题编号。
- `./gradlew :learn:test`、`npm run typecheck`、`npm run build`。

## 替代方案

- 降低 `recall-min-score`：会让大量无关题目硬挂章节，治标不治本。
- 引入中文分词/向量检索：需新依赖/pgvector，当前不引入（AGENTS §2.1.1）；先用轻量关键词匹配。

## 后果

- 正面：错题自动关联不再依赖整句相似度；可对历史任务手动重关联；总结能看出每项对应的错题；详情页与阶段汇总更清晰。
- 负面：关键词匹配可能有少量误关联，得分阈值/停用词需按实际样本继续调优；路径/知识点名称命中权重需要维护。

## 提交记录

- commit-id：4c057a0cc75bd00a6a85f5edac73abfe4641d1fc（PR #100，合并提交）
- 提交信息：`T94-96(learn): 错题关键词关联、总结编号与详情页布局`
