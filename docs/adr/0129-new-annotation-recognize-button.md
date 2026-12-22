# ADR-0129 新建标注框选中后立即显示重新识别按钮

- 状态：已实施
- 日期：2026-12-22
- 影响：`AnnotationCanvas.tsx`

## 背景

新建的手工标注框保存后，重新点击选中时编辑框没有「重新识别」按钮；
必须拖动调整框大小让 `boxChanged` 为真后按钮才出现。
原因是按钮渲染条件仅判断 `selected.boxEdited || boxChanged`，而新建标注
`source = MANUAL` 且 `boxEdited = false`，没有其他触发条件。

## 决策

重新识别按钮条件改为：
`selected.source === "MANUAL" || selected.boxEdited || boxChanged`。
手工标注（含新建与编辑过的）选中后即显示重新识别，模型标注保持原行为（调整框后显示）。

## 契约/代码改动清单

- `frontend/src/learn/components/AnnotationCanvas.tsx`

## 测试计划

- `cd frontend && npm run build`
- 手动验证：新增标注并保存后点击选中，编辑框立即显示「重新识别」按钮，无需先调整大小。

## 后果

- 正面：新建标注可直接重新识别匹配题干/题型。
- 负面：手工标注编辑框多一个按钮，布局已通过 flex 换行兼容。

## 提交记录

- commit-id：671cc12
- 提交信息：`fix(learn): 新建标注框选中后显示重新识别按钮 [ai-generated]`
