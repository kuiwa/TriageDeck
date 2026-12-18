# ADR-0097 学习中心：错题标签网格布局与题集打印空白页修复

- 状态：已实施
- 日期：2026-12-18
- 影响：`frontend/src/learn/learn.css`、`frontend/src/learn/components/ExamDocumentView.tsx`
- 依据：任务 #180（enhance）、#181（bugfix）

## 背景

- #180：错题图片下方的「错题标签」列表（`.annotator-list`）每项占一整行，横向留白多、列表过长。
- #181：题集打印点击浏览器打印预览中的「打印/选择打印机」后，打印结果只剩一页且为空白。
  原因：打印时通过 `printing` 状态临时挂载 `createPortal` 打印根节点，并监听 `afterprint` 立即卸载；
  macOS Chrome 在打印预览关闭/系统打印对话框打开时会提前触发 `afterprint`，导致 React 卸载打印内容，
  系统对话框分页时 DOM 已为空。

## 决策

1. **错题标签改网格**：`.annotator-list` 由纵向 flex 改为 CSS Grid，
   `grid-template-columns: repeat(auto-fill, minmax(220px, 1fr))`，一行自适应排列多个标签；按钮 `height: 100%` 保持卡片等高。
   外层「历史作业」列表 `.learn-history-list` 采用同样的自适应网格卡片布局（标题/标签/时间信息纵向排列，空状态跨整行）；
   卡片左侧 4px 颜色条按学科着色（`subjectColor`，语（金）#ca8a04/数/英/物/化/生/史/地/政预置色（避开错题标签红色），未知学科按名称哈希取色）；
   学生标签与学科筛选卡片的统一见 ADR-0098；
   历史作业不再使用可折叠 `Section` 标题与副标题，改为普通 `.learn-card` 面板（`.learn-history-panel`）；
   学生标签点击切换该面板显示/隐藏（首次默认隐藏，切换学生时显示，再次点击当前学生隐藏，`LearnApp` 持有 `historyVisible`）；
   学科筛选卡片（`.learn-subject-tiles` / `.learn-subject-tile`）独立成行放在历史作业网格上方，
   学科集合与计数始终取自全部 `props.tasks`（不随筛选变化），点击筛选中该学科、再次点击取消筛选；
   移除原「全部」按钮与 `learn-subject-tabs` 行。
   错题标签左侧颜色条统一改为红色（`#dc2626`，已删除/正确题保持灰色）。
2. **打印根节点保持挂载**：移除 `afterprint` 卸载逻辑，首次点击打印后打印根节点常驻 DOM（屏幕下由
   `.learn-print-root { display: none }` 隐藏，`@media print` 时显示），由 `printSeq` 递增触发每次 `window.print()`。
3. **多视图互斥**：页面存在完整试卷/错题集/全题集三个 `ExamDocumentView`，每个实例生成唯一打印 ID；
   开始打印时广播 `triagedeck:print-start`，其余实例卸载自己的打印根节点，避免同时打印多份。
4. **「更多操作」卡片视觉优化**：`.learn-more-actions` 改为圆角卡片 + 折叠箭头 + 渐变标题栏；
   操作区改为单行横向按钮栏（`.learn-more-actions-row`，`flex-wrap: nowrap` + 横向滚动），
   任务操作与图片标注操作共处一行，按钮紧凑（最小高 30px、12px 字号、不换行）；
   识别统计区位于按钮行下方独立白底卡片；缩放控件为行内紧凑胶囊组（− / 百分比 / + / 适应宽度）。
5. 不改动后端/接口/契约。

## 契约/代码改动清单

- 前端：`learn.css`（`.annotator-list` 与 `.learn-history-list` 网格布局、按钮等高、`.learn-more-actions` 卡片样式优化）、
  `LearnApp.tsx`（历史作业列表加 `.learn-history-list` 类、学科筛选卡片与 `subjectColor`）、
  `ExamDocumentView.tsx`（`printSeq` 触发打印、打印根节点常驻、跨实例打印互斥事件）
- 文档：本 ADR、`docs/ai-log/T180-181.md`

## 测试计划

- `cd frontend && npm run build`
- 本地确认：错题标签一行显示多个；打印预览选择打印机后页数与内容正常、不再空白；在错题集/全题集打印不会带出其他视图内容。

## 替代方案

- 用定时器延迟卸载打印根节点：仍依赖浏览器事件时机，不可靠，拒绝。
- 隐藏非目标区域直接打印页面 DOM：无法只打印所选题目且改动范围大，拒绝。

## 后果

- 正面：打印在各浏览器/系统打印对话框下保持稳定；错题标签更紧凑。
- 负面：首次打印后打印根节点常驻（屏幕隐藏），会保留一份隐藏的打印 DOM（图片复用缓存 URL，开销较小）。

## 提交记录

- commit-id：（待回填）
- 提交信息：`T180-181(learn): 错题标签网格布局与题集打印空白修复`
