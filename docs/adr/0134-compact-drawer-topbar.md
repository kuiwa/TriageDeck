# ADR-0134 压缩作业详情顶部栏高度

- 状态：已实施
- 日期：2026-12-22
- 影响：`frontend/src/learn/learn.css`

## 背景

作业详情抽屉最上方的吸顶栏 `.learn-drawer-topbar`（标题「作业详情」+ 关闭按钮）高度偏大，
占用移动端有限的垂直空间；其中「关闭」按钮沿用全局 `.learn-secondary` 的 9px/16px 内边距和 14px 字号。

## 决策

- 桌面端：`.learn-drawer-topbar` 内边距 12px 20px → 7px 20px，字号 14px → 13px，下边距 14px → 10px；
  内部 `.learn-secondary` 按钮缩小为 `padding: 4px 12px; font-size: 12px; border-radius: 6px`。
- 移动端（≤640px / ≤600px）：内边距降至 5px，下边距 8px，关闭按钮 `3px 10px`。

## 契约/代码改动清单

- `frontend/src/learn/learn.css`

## 测试计划

- `cd frontend && npm run build`
- 手动验证：作业详情顶部栏高度明显降低，标题与关闭按钮仍清晰可点。

## 后果

- 正面：吸顶栏更紧凑，移动端可见图片/题集区域更大。
- 负面：无（关闭按钮点击区域仍满足基本可点尺寸）。

## 提交记录

- commit-id：0e74139
- 提交信息：`style(learn): 压缩作业详情顶部栏高度 [ai-generated]`
