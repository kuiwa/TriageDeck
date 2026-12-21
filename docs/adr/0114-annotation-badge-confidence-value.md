# ADR-0114 标记框 AI 置信徽标显示置信度数值

- 状态：已实施
- 日期：2026-12-21
- 影响：`frontend/src/learn/components/AnnotationCanvas.tsx`

## 背景

标记框上的徽标只显示「AI 低置信 / AI 高置信」，排查识别质量时需要看到实际置信度数值（如 0.42）。

## 决策

徽标文案改为 `AI 低置信 0.42` / `AI 高置信 0.93`，使用 `annotation.confidence.toFixed(2)`；手工标注仍显示「手工」。不改变阈值（`LOW_CONFIDENCE = 0.85`）与接口字段。

## 契约/代码改动清单

- `frontend/src/learn/components/AnnotationCanvas.tsx`：徽标拼接置信度数值

## 测试计划

- `cd frontend && npm run build`
- 打开图片页：AI 标记框徽标显示两位小数置信度，低置信（<0.85）橙色样式不变。

## 后果

- 正面：直观看到每个 AI 标记的置信度数值，便于判断阈值与识别效果。
- 负面：徽标略宽，极端窄框可能超出框体（原已绝对定位，不影响交互）。

## 提交记录

- commit-id：92cf8d6
- 提交信息：`feat(learn): 标记框显示 AI 置信度数值 [ai-generated]`
