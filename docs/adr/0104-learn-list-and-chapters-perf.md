# ADR-0104 学习中心：接口延迟优化（任务列表摘要与章节查询）

- 状态：已实施
- 日期：2026-12-20
- 影响：`LearnTaskSummaryView`、`LearnTaskRepository`、`LearnTextbookRepository`、`LearnTaskService`、前端任务列表加载、迁移 V21

## 背景

学习中心接口延迟大：`/tasks/{id}` 900ms~2.69s、`/tasks/{id}/chapters` 400~950ms。定位到：
1. 前端加载任务列表时对最多 50 个任务并发请求完整详情（N+1，单次数 MB）；
2. 章节接口缺少 `learn_textbook_chunk(chapter_id, ordinal)` 索引且对每章做多个相关子查询并返回整章正文，但标注下拉只需要 id/path。

## 决策

1. **方案 A（前端去掉 N+1）**：`LearnTaskSummaryView` 增加 `gradeId/grade/subject/wrongCount/examDate/deprecated`
   （SQL 一次查询 join 年级并统计错题数），列表页仅渲染摘要；选中任务后再请求一次 `GET /tasks/{id}` 懒加载详情
   （前端 `Task.detailed` 标记）；`onReload` 仍刷新当前详情与列表。
2. **方案 C（章节查询）**：
   - 迁移 `V21__learn_chunk_chapter_index.sql` 增加 `(chapter_id, ordinal)` 索引；
   - `LearnTextbookRepository.chapters` 改为一次 join 聚合（`group by chapter_id` 预聚合后左连接），避免逐章相关子查询；
   - 新增 `chaptersLite`（仅 id/parentId/ordinal/title/path/页面/知识点，`charCount=0` 且无正文），`GET /tasks/{taskId}/chapters` 使用轻量版。

## 契约/代码改动清单

- 后端：`LearnTaskSummaryView`、`LearnTaskRepository.findPage`、`LearnTextbookRepository.chapters/chaptersLite`、`LearnTaskService.taskChapters`、V21 迁移
- 前端：`api.ts`（TaskSummary 新字段）、`LearnApp.tsx`（列表摘要渲染、按需加载详情、`summaryToTask`）
- 文档：`docs/02b-contract.md`（#37/#61）、`docs/api/openapi.yaml`、`frontend/src/shared/api/schema.d.ts`

## 测试计划

- `./gradlew :learn:test`
- `cd frontend && npm run build`
- 本地验证：任务列表首屏不再发起 N+1 详情请求；点击任务后只请求一次详情；标注画布章节下拉正常显示并可定位知识点。

## 后果

- 正面：列表首屏请求数从 N+1 降为 1 个摘要接口 +（点击时）1 个详情；章节接口去掉整章正文与缺失索引。
- 负面：列表摘要不再携带 `publisher/edition` 等未使用字段；详情在打开时多一次请求（可接受）。

## 提交记录

- commit-id：9773867
- 提交信息：`perf(learn): 任务列表懒加载详情与章节查询优化`
