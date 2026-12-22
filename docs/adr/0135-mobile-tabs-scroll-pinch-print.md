# ADR-0135 移动端题集标签同行、页面切换跳动、双指缩放与打印修复

- 状态：已实施
- 日期：2026-12-22
- 影响：`frontend/src/learn/learn.css`、`AnnotationCanvas.tsx`、`ExamDocumentView.tsx`、`LearnApp.tsx`

## 背景

移动端反馈四个问题：
1. 图片 / 错题集 / 全题集 / 完整试卷四个标签在窄屏上被 `.learn-subject-tiles` 的单列网格排成多行，占用空间。
2. 切换页码时偶尔视图跳到最上端：ADR-0132 为了等图片加载完成，用 `imageUrlId === image?.id` 控制 `<img>` 渲染，
   切换页面时旧图卸载、新图 blob 加载前图片区域高度塌陷，抽屉滚动位置被浏览器钳制回顶部。
3. 双指缩放未生效：图片表面仍是 `touch-action: pan-x pan-y`，浏览器接管触摸滚动并在第二指移动前触发
   `pointercancel`/吞掉 `touchmove`；同时单指平移依赖原生滚动，未走 pointer 逻辑。
4. 点击打印无反应：`window.print()` 被放在 rAF + `setTimeout` 中，移动端浏览器要求在用户手势调用栈内同步调用，
   延迟后丢失用户激活被忽略。

## 决策

- **标签同行**：≤640px 下 `.exam-tab-tiles` 固定 `grid-template-columns: repeat(4, minmax(0,1fr))`，
  隐藏副标题 `small`，缩小内边距/字号，保持一行显示。
- **页面切换不再跳动**：`<img>` 不再按 `imageUrlId` 条件卸载，新图加载完成前保留上一张图以维持高度；
  `imageUrlId` 仅用于定位 effect 判断新图是否就绪。
- **双指缩放与单指平移**：`.annotator-surface.viewing` 及其中的 `.box` 改为 `touch-action: none`（只影响图片区域，
  页面其它区域保持原生滚动）；`beginPan` 对触摸也 `setPointerCapture` 并统一由 pointermove 更新
  `scrollLeft/scrollTop`；两指触摸由非被动 touch 监听拦截并缩放（1~3 倍），双指同时可平移，单指仍平移图片。
- **打印**：移除 `printSeq`/`reportPrintSeq` 延迟打印 effect；`flushSync` 渲染打印内容后在手势调用栈内
  直接同步调用 `window.print()`；监听 `afterprint` 清理打印内容状态。

## 契约/代码改动清单

- `frontend/src/learn/learn.css`
- `frontend/src/learn/components/AnnotationCanvas.tsx`
- `frontend/src/learn/components/ExamDocumentView.tsx`
- `frontend/src/learn/LearnApp.tsx`

## 测试计划

- `cd frontend && npm run build`
- 手动验证（移动端）：
  - 四个题集标签同一行显示；
  - 切换页码不再跳到顶部，图片区域高度稳定；
  - 图片上两指缩放流畅且不影响图片外页面滚动，单指可平移；
  - 点击打印弹出系统打印预览。

## 后果

- 正面：移动端浏览与打印体验明显改善。
- 负面：图片区域单指平移改由 JS 驱动（无原生惯性滚动）；打印内容不再等待额外延迟，图片可能尚未完全加载（可接受）。

## 修订 2026-12-22（手机端仍多行）

移动端反馈仍为多行（部分手机视口宽度大于 640px 或媒体规则未命中）。改为无条件生效：
- 基础规则 `.learn-subject-tiles.exam-tab-tiles` 直接设 `grid-template-columns: repeat(4, minmax(0, 1fr))` 与 `gap: 6px`；
- `.exam-tab-tile` 设 `min-width: 0`，`strong` 设 `white-space: nowrap`；
- 移动端仅保留紧凑样式（高度/内边距/隐藏副标题）。

## 提交记录

- commit-id：be81f0c
- 提交信息：`fix(learn): 移动端题集标签同行、页面切换跳动、双指缩放与打印修复 [ai-generated]`
