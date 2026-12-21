# ADR-0109 作业详情章节列表缓存（切换标签不再重复请求）

- 状态：已实施
- 日期：2026-12-21
- 影响：`frontend/src/learn/components/AnnotationCanvas.tsx`

## 背景

作业详情中「图片 / 错题集 / 全题集 / 完整试卷」用条件渲染切换。切到其它标签时 `AnnotationCanvas` 被卸载，
切回图片页时重新挂载，其 `useEffect` 再次调用 `GET /api/learn/tasks/{taskId}/chapters`，
于是每次切换标签都会重复请求章节列表（接口虽已轻量化，仍是不必要的往返）。

## 决策

在 `AnnotationCanvas` 模块级按「任务 id + 教材绑定字段（gradeId/grade/subject/publisher/edition）」缓存章节列表，
并用 in-flight Promise 去重并发请求；请求失败不缓存（下次仍可重试）。
同一任务再次打开或切回图片标签直接使用缓存；修改任务年级/教材后绑定字段变化，缓存键变化会重新请求。

## 契约/代码改动清单

- `frontend/src/learn/components/AnnotationCanvas.tsx`：新增 `chaptersCache` / `chaptersInFlight` / `chaptersCacheKey` / `loadTaskChapters`，effect 改为按缓存键读取

## 测试计划

- `cd frontend && npm run build`
- 打开作业详情图片页后切换「错题集」「全题集」「完整试卷」再切回「图片」，网络面板不再出现 `/tasks/{id}/chapters`；
  切换到另一个作业首次打开时仍会请求一次；修改档案/教材绑定后再次打开会重新请求。

## 后果

- 正面：消除标签切换的重复章节请求；同一会话内重复查看同一作业零请求。
- 负面：会话内长期保留章节轻量列表（每任务约数 KB）；在其它入口修改教材绑定后，当前会话内旧键缓存不会被主动清理（新键会重新请求，旧键不再命中）。

## 提交记录

- commit-id：0cc1da3
- 提交信息：`perf(learn): 缓存作业章节列表避免切换标签重复请求 [ai-generated]`
