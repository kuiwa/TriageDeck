# ADR-0073 详情统计恢复、题集与标注交互优化、打印预览修复

- 状态：已实施
- 日期：2026-12-17
- 影响：`LearnApp`、`AnnotationCanvas`、`learn.css`、`learn/api.ts`、`LearnTaskService`/`Repository`、V17、契约/OpenAPI/schema

## 背景

任务 #127–#131、#135–#141、#143：
- 指标统计从详情移到了顶部 dashboard，不再是详情里的识别统计；需要删除 dashboard 并恢复详情统计。
- 删除标注会让题目从全题集消失，实际应只删除标记框、题目标记为正确。
- 题集标题缺少题目数量，题号仍按列表序号而非原试卷题号。
- 标注需要取消「编辑标注」按钮、点击标记/标签即编辑、浮层长按拖动、未保存离开确认、移动端删除按钮可见；题干输入框自适应。
- 标注图例/提示文字与筛选按钮冗余；识别本页/隐藏图片/隐藏标记/缩放需要收纳进「更多操作」；错题集应移到图片上方。
- 打印预览空白（打印 CSS + 抽屉内绝对定位裁剪）。

## 决策

1. **#127**：删除 `learn-dashboard` 四张指标卡，恢复详情内 `.learn-stats` 开关（localStorage 持久化）与 TP/FN/FP/Total/Recall/Precision/Accuracy；移除顶部统计开关/统计条。
2. **#128**：`DELETE /api/learn/tasks/{taskId}/annotations/{annotationId}` 不再物理删除或置 `DELETED`，改为 `status=CORRECT`（保留 `auto_status` 以继续计 FP）；V17 将历史 `DELETED` 回填为 `CORRECT`；`allBook` 保留正确题、排除已合并源题目，`wrongBook` 仅 `WRONG`。
3. **#129/#130**：错题集/全题集标题与工具栏显示 `（N）`；题号从题目原文/题干/标签首行提取 `第N题`、`(N)`、`N.` 等原题号，没有题号时才按列表顺序生成。
4. **#131**：移除显式 view/edit 模式与「编辑标注/退出编辑」；点击标记框或错题标签即选中并显示编辑浮层。未保存修改在点击图片空白等非标记/非编辑框区域时弹窗确认：确认保存、取消丢弃。浮层支持长按任意非控件区域拖动；删除按钮与保存按钮同行，删除在前、更小、红色；`.annotator-surface` 改为 `overflow: visible` 并调整移动端布局保证删除按钮可见。题干 textarea 按 `scrollHeight` 自动增高。
5. **#135/#136**：移除 `.annotator-legend` 图例和两段操作/拍照提示；标记框 badge 直接显示「AI 高置信 / AI 低置信 / 手工」。
6. **#137/#141**：详情不再展示 `.learn-task-meta`（作业 ID 及同学区元信息），仍可通过「编辑信息」修改；错题集上移到 `AnnotationCanvas` 图片上方。
7. **#138–#140**：AnnotationCanvas 新增「更多操作」折叠区，收纳「识别本页」「隐藏图片/显示图片」「隐藏标记/显示标记」「缩放/适应宽度」；移除「只看错题」「只看删除」按钮及旧 filter 状态。
8. **#143**：打印内容通过 `createPortal` 渲染到 `document.body > .learn-print-root`，渲染后下一帧调用 `window.print()`，`afterprint` 清理；打印 CSS 仅隐藏非打印根节点，移除 `body * { visibility:hidden }` + 抽屉内绝对定位方案。

## 契约/代码改动清单

- `docs/02b-contract.md`：#38/#46 语义与字段补充；`docs/api/openapi.yaml` + `frontend/src/shared/api/schema.d.ts`。
- `app/src/main/resources/db/migration/V17__learn_question_versions_merge_order.sql`。
- `learn/.../LearnTaskService.java`、`LearnTaskRepository.java`、`LearnAnnotationController.java`、`LearnQuestion*Request.java`。
- `frontend/src/learn/LearnApp.tsx`、`frontend/src/learn/components/AnnotationCanvas.tsx`、`frontend/src/learn/api.ts`、`frontend/src/learn/learn.css`。
- `docs/db/schema-v1.md`、`docs/traceability.md`、`docs/ai-log/`。

## 测试计划

- `CrossPageQuestionMergerTest`、`QuestionBlockGrouperTest`、`LearnTaskStatsTest` 等 `./gradlew :learn:test`。
- 前端 `npm run typecheck && npm run build`。
- 手工验证：详情统计开关、删除标记后全题集保留、原题号显示、点击编辑/长按拖动/未保存确认、移动端删除按钮、更多操作收纳、错题集位置、打印预览。

## 替代方案

- 保留 dashboard 并在详情重复放统计：不符合「删除 dashboard」要求，不采用。
- 删除标注继续物理删除：会丢失题目与 FP 统计依据，不采用。
- 使用 `visibility:hidden` 打印：受抽屉 fixed/overflow 祖先裁剪导致空白，改用 portal 独立打印根节点。

## 后果

- 正面：详情聚焦识别统计；题目删除语义清晰、全题集完整；标注交互更顺手；打印可预览且不裁剪。
- 负面：历史 `DELETED` 迁移为 `CORRECT` 后，旧前端若按 `DELETED` 判断需同步更新（本仓库前端已同步）。

## 提交记录

- commit-id：`0f1ff56`
- 提交信息：`T127-143(learn): 详情统计、题集标注交互、题目版本合并与跨页打印修复`
