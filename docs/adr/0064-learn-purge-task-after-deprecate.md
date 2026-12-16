# ADR-0064 废弃后才能彻底删除任务

- 状态：已实施
- 日期：2026-12-16
- 影响：`LearnTaskService`、前端任务详情、OpenAPI/契约
- 关联：ADR-0061（废弃标记）

## 背景

#108：需要新增彻底删除任务（数据库与磁盘文件都删除），但必须避免误删正常任务；用户确认先废弃后才能删除，且未废弃时隐藏删除按钮。

## 决策

1. `LearnTaskService#deleteTask` 校验 `deprecated=true`，未废弃返回 `409`（不删除任何数据）；已废弃才物理删除任务行（级联图片/标注/总结/阶段关联）并清理上传与预览目录。
2. 前端任务详情抽屉「更多操作」中仅当任务已废弃时显示「彻底删除任务」危险按钮；点击二次确认，成功后关闭抽屉并刷新列表。
3. 后端仍独立校验，不能靠前端隐藏绕过。

## 契约/代码改动清单

- 后端：`LearnTaskService`（`canPurge`/`deleteTask`）
- 前端：`frontend/src/learn/LearnApp.tsx`（更多操作、确认与刷新）
- 契约/OpenAPI：`DELETE /api/learn/tasks/{taskId}` 增加 409 语义

## 测试计划

- `LearnTaskServiceTest#should_only_purge_deprecated_task`：未废弃不可删、已废弃可删。
- `npm run typecheck && npm run build`。

## 替代方案

- 直接允许删除：误删风险高且与「先废弃」要求冲突，不采用。
- 仅软删除：用户要求数据库也删除，不采用。

## 后果

- 正面：删除不可逆但受两步保护；磁盘目录同步清理。
- 负面：已在阶段汇总中被引用的任务会随级联规则从关联表移除（原有删除语义）。

## 提交记录

- commit-id：d3940e4（本批次统一提交）
- 提交信息：`T108(learn): 废弃后允许彻底删除任务`
