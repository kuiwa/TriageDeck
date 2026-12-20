# ADR-0102 学习中心：移动端错题标注交互与页面适配

- 状态：已实施
- 日期：2026-12-20
- 影响：`frontend/src/learn/components/AnnotationCanvas.tsx`、`frontend/src/learn/components/ExamDocumentView.tsx`、`frontend/src/learn/LearnApp.tsx`、`frontend/src/learn/learn.css`
- 依据：移动端错题标注工具问题汇总（2026-12-20）

## 背景

安卓手机端存在：页面宽度超出屏幕；打印按钮无响应；编辑面板过大遮挡图片；查看态无法拖动图片、长按弹出系统菜单；
点击标注框/空白处出现异常跳转；进入编辑后依赖顶部按钮才能退出等问题。

## 决策

1. **页面宽度适配**：`html/body/#root/.learn` 限制最大宽度并隐藏横向溢出；`.learn-main/.learn-card` 使用 `box-sizing: border-box`；
   `.learn-header` 允许换行；`.learn-drawer` 改为 `width: 100%; max-width: 980px`；弹窗宽度改为 `min(..., 100%)`；
   移动端网格列宽使用 `min(220px, 100%)`，`wrong-book-toolbar` 允许换行。
2. **图片手势**：
   - 查看态允许原生触摸滚动 `.annotator-viewport`（`touch-action: pan-x pan-y`，桌面鼠标用 pointer 拖动滚动）；
   - 轻点标注框选中并打开编辑面板；未选中时拖动标注框/图片空白处均为平移图片（触摸由原生滚动处理，滚动时 pointercancel 不触发选中）；
   - 选中后拖动标注框本体可移动标注位置，拖动四角手柄缩放（触摸端手柄 20px 外扩）；
   - 禁用图片与画布的长按系统菜单/预览（`onContextMenu` 阻止、`-webkit-touch-callout: none`、图片 `pointer-events: none`、`user-select: none`）；
   - 不再依赖顶部「编辑标注」按钮；顶部按钮改为「新增标注/取消新增」用于绘制新框。
3. **编辑面板**：
   - 通过 `createPortal` 渲染为 `position: fixed` 顶层浮层（`.annotator-form-popover`），锚定在标注框上方、可超出图片范围并被限制在视口内；
   - 面板紧凑化（宽度 `min(320px, 100vw-16px)`、移动端 `min(300px, 100vw-12px)`、12px 字号、压缩间距、最大高度内滚动）；
   - 点击面板外区域关闭：有未保存修改时确认保存/放弃，无修改直接关闭；关闭后恢复拖动图片；
   - 面板顶部保留拖动把手（长按/拖动移动面板，限制在窗口内）。
4. **打印**：`startPrint` / 阶段汇总打印使用 `flushSync` 同步提交打印根节点，再经双 `requestAnimationFrame + setTimeout` 调用 `window.print()`，
   确保移动端打印前 DOM 已渲染；保留与 `afterprint` 无关的常驻打印根节点。

## 契约/代码改动清单

- 前端：`AnnotationCanvas.tsx`（手势/浮层/绘制模式重构）、`ExamDocumentView.tsx`（打印时序）、`LearnApp.tsx`（阶段汇总打印时序）、`learn.css`（移动端适配与浮层样式）

## 测试计划

- `cd frontend && npm run build`
- 移动端确认：页面无横向滚动；打印弹出系统打印预览；查看态拖动图片、轻点标注框在框上方出现紧凑编辑面板、点面板外退出并恢复拖动；不再出现系统菜单或异常跳转。

## 后果

- 正面：移动端可单手查看、拖动与编辑；面板不再遮挡整屏；打印可用。
- 负面：触屏选中前拖动图片、选中后才可移动标注框，需要先轻点一次框。

## 提交记录

- commit-id：（待回填）
- 提交信息：`fix(learn): 移动端错题标注交互与打印适配`
