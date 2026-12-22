# ADR-0136 移动端输入时键盘不要将编辑浮层推出可见区域

- 状态：已实施
- 日期：2026-12-22
- 影响：`AnnotationCanvas.tsx`

## 背景

移动端点击编辑框内的题干输入框后，软键盘弹出，编辑浮层（`position: fixed`）被推到屏幕最上方甚至完全不可见。
原因：
- 定位只使用 `window.innerHeight`，iOS 软键盘弹出时 `window.innerHeight` 不变而 `visualViewport.height` 缩小，
  浮层仍按原高度计算位置；
- 浏览器为让输入框可见会滚动页面/抽屉，浮层跟随锚点计算后可能落到可视区域之外；
- 键盘弹出后浮层高度超过剩余可见高度时没有收缩，内部输入框无法滚动到可见位置；
- 之前拖动过的 `formOffset` 位移没有在聚焦时重置，会叠加到锚点上。

## 决策

编辑浮层定位改为基于 `window.visualViewport` 的可见区域计算（无则回退 `window.innerWidth/innerHeight`）：
- 可用区域 = `visualViewport.offsetTop` 到 `offsetTop + height`，并扣除抽屉/页面吸顶栏；
- 浮层高度超过可用区域时动态设置 `maxHeight`（允许内部滚动），键盘收起后恢复 CSS 默认值；
- 左右与上下位置全部限制在可见区域内，输入框聚焦时自动调整浮层内部 `scrollTop` 使输入框可见；
- 聚焦时重置 `formOffset` 为 0，避免拖动位移叠加；
- 监听 `visualViewport` 的 `resize` / `scroll` 以及编辑框 `focusin` / `focusout`，在键盘弹出/收起的过渡时间点
  （立即、120ms、320ms）重新计算位置。

## 契约/代码改动清单

- `frontend/src/learn/components/AnnotationCanvas.tsx`

## 测试计划

- `cd frontend && npm run build`
- 手动验证（移动端）：点击错题描述、题干、题型等输入框弹出键盘后，编辑框仍完整留在键盘上方可见并可滚动；
  收起键盘后恢复原位置与大小。

## 后果

- 正面：移动端填写题干/错题描述时编辑框不被键盘遮挡或推出屏幕。
- 负面：键盘收起后定位会有短暂延迟重算；浮层在可视区域较小时变成可滚动面板。

## 提交记录

- commit-id：（待回填）
- 提交信息：`fix(learn): 移动端输入时保持编辑浮层在键盘上方可见 [ai-generated]`
