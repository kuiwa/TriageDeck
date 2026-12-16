# ADR-0068 错题框调整预览保持与移除撤销按钮

- 状态：已实施
- 日期：2026-12-16
- 影响：前端 `frontend/src/learn/components/AnnotationCanvas.tsx`

## 背景

#112：拖动/缩放错题框后，点击任意位置会立刻回到原处（`onPointerDown`/`pick` 清空单一 pending）。期望：未点「保存修改」前预览持续保持，仅保存才落库；退出编辑或切换图片/任务才恢复原样；并删除「撤销框调整」按钮。

## 决策

1. `pending` 从单一对象改为按 annotation id 索引的 `pendingById`（含 ref 同步），多个标注可同时保留未保存调整。
2. 点击空白、选中其它标注、切换筛选都不清空 pending；再次拖动/缩放以 pending 框为起点；渲染优先使用 pending 框。
3. 仅「保存修改」成功后移除该标注 pending 并落库；退出编辑、切换任务/图片时丢弃所有未保存预览。
4. 删除「撤销框调整」按钮与 `undoPending`。

## 契约/代码改动清单

- 前端：`frontend/src/learn/components/AnnotationCanvas.tsx`

## 测试计划

- `npm run typecheck && npm run build`；手工验证：拖动后点击别处/切换选中不恢复、再次拖动保持、保存后生效、退出编辑恢复、无撤销按钮。

## 替代方案

- 每次点击自动保存：会误改数据，不采用。

## 后果

- 正面：交互符合预期，避免误判为回弹。
- 负面：未保存的多框调整需要退出/保存前自行确认（无撤销按钮）。

## 提交记录

- commit-id：d3940e4（本批次统一提交）
- 提交信息：`T112(learn): 错题框调整预览保持并移除撤销按钮`
