# ADR-0056 任务管理、一次性识别/总结、TP/FN/FP 统计与图片预览

- 状态：已实施（仓库侧）
- 日期：2026-12-15
- 影响：`:learn`、前端学习中心、Flyway V12、契约/OpenAPI/生成类型
- 依赖：ADR-0050（OCR）、ADR-0052（状态/筛选）、ADR-0053（统计）、ADR-0054（诊断）、ADR-0055（rich_layout）

## 背景

任务 #82–#91：自动关联知识点失败、任务改名/复制、总结混入其他学科内容、重复识别/总结不置灰、
标签与追加图片、图片加载慢、标注颜色、统计口径改为 TP/FN/FP、移除正确标记与调试入口。

## 决策

1. **自动关联（#82）**：`LearnRetrievalService#locate` 使用 label/题干首行等短查询，依次尝试
   任务教材+单元 → 任务教材 → 同学科/年级，低于阈值不硬挂；模型落库、手工新增、修改标注统一复用。
2. **总结串学科（#84）**：`LearnSummaryService` 按任务 `TaskScope`（教材+单元）召回并记录
   `action=learn_summary_generated` 日志（gradeId/subject/grade/textbookId/candidates）；
   前端按 `summary.taskId` 展示并丢弃过期 Promise。
3. **V12 迁移**：`learn_upload_task.analysis_count`、`learn_task_image.analyzed_at`、
   `learn_annotation.auto_status`（回填旧数据）。
4. **一次性操作（#85）**：整任务最多初始识别 + 一次重新识别（`analysisCount >= 2` → 409）；
   单页 `analyzed_at` 非空 → 409；摘要已存在 → 409；前端对应按钮置灰。
5. **追加图片（#86）**：已有分析结果的任务追加图片不再重置 PENDING，保留旧标注与状态，新页 `analyzed=null`；
   标签为 `N · 错 M`，按钮「识别本页」；上传提示一页一张。
6. **改名/复制（#83/#87）**：`PATCH /api/learn/tasks/{taskId}`、`POST /api/learn/tasks/{taskId}/copy`；
   复制只复制创建信息与图片文件，不复制标注/总结，名称加「（副本）」。
7. **图片加速（#88）**：图片接口支持 `variant=preview`（最大边 1600 JPEG，磁盘缓存）与
   ETag/`Cache-Control: private, max-age=86400`/304；前端缓存 objectURL 并预加载下一页；
   `onReload` 只刷新当前任务详情。
8. **颜色（#89）**：置信度 ≥0.85 蓝、<0.85 橙、手工修改红。
9. **统计（#90）**：TP/FN/FP/Total/Recall/Precision/Accuracy；`auto_status` 保留模型原始判定，
   `Total = TP + FN`，`Accuracy = TP/Total`。
10. **界面精简（#91）**：隐藏 CORRECT 标注与相关按钮/筛选；移除 OCR/红迹/诊断前端开关与面板
    （后端诊断接口保留）。

## 契约/代码清单

`V12__learn_task_controls.sql`、`LearnTaskService`、`LearnTaskRepository`、`LearnTaskController`、
`LearnAnalysisService`、`LearnSummaryService`、`LearnRetrievalService`、`LearnUploadStore`、
`LearnTaskStatsView`、`LearnTaskView`、`LearnImageView`、`LearnAnnotationView`、`LearnTaskRenameRequest`、
前端 `LearnApp.tsx`、`api.ts`、`AnnotationCanvas.tsx`、`learn.css`、契约/OpenAPI/schema、traceability、ai-log。

## 测试计划

`:learn:test`（统计、召回、解析、汇总等），`npm run typecheck`/`build`，`LearnSqlIT`（需 Docker）。

## 替代方案

- 用前端缓存计算统计：改为后端统一口径；
- 复制标注只改 ID：不符合「全新任务」要求，改为只复制图片文件；
- 前端下载原图缩放：浪费带宽，改为服务端预览 + ETag。

## 后果

- 正面：一次性约束明确、任务可改名/复制/追加图片、统计口径清晰、图片加载更快、界面更聚焦。
- 负面：追加图片/二次识别后需注意旧状态与总结不变；旧 `auto_status` 回填为推断值。

## 提交记录

- commit-id：`cc27ac1`（功能）；squash 合并 `feae6795`（PR #97）
- 提交信息：`T82-91(learn): 任务管理、一次性识别、统计口径与图片预览`
- 验证：`./gradlew :learn:test` 通过；`npm run typecheck`、`npm run build` 通过；CI 231 与 CD 101 成功；线上健康端点与学习中心 200。
