# ADR-0131 移动端图片区域支持两指缩放

- 状态：已实施
- 日期：2026-12-22
- 影响：`AnnotationCanvas.tsx`

## 背景

移动端触摸屏无法在标注图片上两指放大缩小，只能使用「更多操作」里的缩放按钮。
浏览器默认的双指手势会缩放整个页面或触发页面滚动，需要只拦截图片区域内的双指手势，
同时保留单指滑动平移与图片区域外的原生页面滚动。

## 决策

在 `AnnotationCanvas` 表面（`.annotator-surface`）上监听原生非被动触摸事件：
- `touchstart` / `touchmove`：仅当同时存在两个触点时 `preventDefault()` 拦截默认手势，
  记录起始两指距离、起始 zoom 与中点；按距离比例计算新 zoom（限制在 1~3）。
- 缩放时围绕两指中点保持内容位置：根据当前视口滚动与前后中点计算新的
  `scrollLeft/scrollTop`，通过 `flushSync` 同步更新 `zoom` 后立即写入滚动位置，
  支持缩放同时双指整体移动。
- 起始两指手势时取消正在进行的单指平移/标注框拖动（清除未保存的拖动位移），
  避免缩放误改标注坐标。
- `touchend` / `touchcancel`：触点数小于 2 时结束缩放，剩余单指恢复原生
  `touch-action: pan-x pan-y` 滚动。
- iOS Safari 额外监听 `gesturestart` / `gesturechange` 并 `preventDefault()`，
  阻止页面整体缩放。
- Pointer Events 中忽略非主触点，并在缩放期间忽略移动/抬起事件，避免与单指逻辑冲突。

## 契约/代码改动清单

- `frontend/src/learn/components/AnnotationCanvas.tsx`

## 测试计划

- `cd frontend && npm run build`
- 手动验证（移动端）：图片区域两指缩放围绕中点放大/缩小（1~3 倍），页面不整体缩放；
  单指拖动图片仍可平移，图片区域外页面正常滚动；缩放开始不会移动已有标注框。

## 后果

- 正面：图片浏览可自然双指缩放，且不影响原有单指平移与页面滚动。
- 负面：两指按下时若正好在标注框上，会取消当次框拖动（不会破坏已保存坐标）；
  部分旧版浏览器对 `gesture*` 事件支持有限，但触摸事件路径仍可用。

## 提交记录

- commit-id：2205c51
- 提交信息：`feat(learn): 移动端图片区域支持两指缩放 [ai-generated]`
