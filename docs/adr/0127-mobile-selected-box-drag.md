# ADR-0127 修复移动端长按选中标注框后拖动距离很短

- 状态：已实施
- 日期：2026-12-22
- 影响：`frontend/src/learn/learn.css`

## 背景

移动端触摸屏上，长按选中标注框后拖动只能移动很短一段距离就停住。
`AnnotationCanvas` 的拖动逻辑按 pointer 事件持续更新待保存坐标，但查看态 CSS 为
`.annotator-surface.viewing .box { touch-action: pan-x pan-y; }`；选中框仍继承该规则，
触摸滑动会被浏览器识别为页面滚动，随即触发 `pointercancel`，`interaction.current` 被清空，
拖动中断。

## 决策

选中状态的标注框及其缩放手柄显式覆盖为 `touch-action: none`：
```css
.annotator-surface.viewing .box.selected,
.annotator-surface.viewing .box.selected .box-handle {
  touch-action: none;
}
```
未选中的框仍保持 `pan-x pan-y`，触摸滑动继续用于平移图片。

## 契约/代码改动清单

- `frontend/src/learn/learn.css`

## 测试计划

- `cd frontend && npm run build`
- 手动验证：移动端长按选中标注框后可连续拖动到任意位置，不再中途停止。

## 后果

- 正面：选中框拖动由 pointer 事件完整接管，触摸端可精确移动标注。
- 负面：选中框上单指滑动不会滚动页面（可点击空白处取消选中后再滑动）。

## 提交记录

- commit-id：671cc12
- 提交信息：`fix(learn): 修复移动端选中标注框拖动距离很短 [ai-generated]`
