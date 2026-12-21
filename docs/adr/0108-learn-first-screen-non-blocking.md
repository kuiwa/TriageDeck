# ADR-0108 学习中心首屏：运行期配置不阻塞解析与首屏非必需请求延迟加载

- 状态：已实施
- 日期：2026-12-21
- 影响：`frontend/index.html`、`frontend/landing/index.html`、`frontend/learn/index.html`、`frontend/src/learn/LearnApp.tsx`

## 背景

打开学习中心默认进入「学生档案」首屏时，页面在展示学生与档案卡片前就发起了多个非必需请求：

- `GET /api/learn/textbook-options`（仅「添加/编辑年级/教材」弹窗需要教材基础选项）；
- `GET /api/learn/capabilities`（仅控制管理员菜单显隐）；
- `GET /api/learn/tasks`（首屏未选档案标签时不渲染作业卡片，且带 childId 为空时还会重复请求一次）；
- `GET /api/learn/stage-reports`（仅选中档案标签后展示汇总卡片时需要）；
- `GET /api/learn/tasks/units`（仅「添加作业」弹窗需要）。

另外入口 HTML 的 `<script src="/runtime-config.js">` 是同步脚本，会阻塞 HTML 解析并串行等待一次 RTT。

## 决策

1. 三个 Vite 入口页的 `/runtime-config.js` 加 `defer`，不再阻塞 HTML 解析，与模块脚本/样式并行下载；
   它仍在模块脚本之前按文档顺序执行，`window.__TD_CONFIG__` 对 `userManager` 初始化可用（ADR-0107 之后静态资源已带 hash 长缓存）。
2. 新增 `runWhenIdle` 工具（`requestIdleCallback`，不支持时退回 `setTimeout(0)`），把首屏非必需请求推迟到首屏绘制后的空闲时段：
   - `capabilities`、`tasks`、`stageReports` 改为空闲时请求，组件卸载/依赖变化时取消；
   - `tasks` 等 `children` 成功返回后再发起，去掉 childId 为空时的重复请求；
   - 各请求完成后照常写入状态，行为与原接口契约一致。
3. `textbookOptions` 改为按需加载：移除挂载时的请求，在打开「添加年级 / 教材」或「修改教材绑定」弹窗时才请求一次并缓存结果（失败允许下次重试）；
   弹窗内加载中显示提示，不误报「知识库还没有教材」。
4. `units` 仅在「添加作业」弹窗打开时请求，关闭弹窗清空。

## 契约/代码改动清单

- `frontend/index.html` / `frontend/landing/index.html` / `frontend/learn/index.html`：`runtime-config.js` 加 `defer`
- `frontend/src/learn/LearnApp.tsx`：`runWhenIdle`；capabilities/tasks/stageReports 延迟；textbookOptions 按弹窗按需加载；units 按弹窗加载

## 测试计划

- `cd frontend && npm run build`
- 首屏网络面板确认：打开学生档案只立即请求 `/api/learn/children`，空闲后才出现 `/api/learn/capabilities`、`/api/learn/tasks`、`/api/learn/stage-reports`；
  未打开「添加档案」弹窗前不请求 `/api/learn/textbook-options`，未打开「添加作业」弹窗前不请求 `/api/learn/tasks/units`。
- 手动验证：打开添加/编辑档案弹窗后教材选项正常加载并可提交；添加作业弹窗单元下拉正常；管理员菜单仍显示。

## 后果

- 正面：首屏先渲染学生与档案卡片，非必需请求不阻塞首屏，减少一次重复 tasks 请求；入口 HTML 解析不被同步脚本阻塞。
- 负面：管理员菜单在空闲回调后才出现；教材选项在首次打开档案弹窗时有短暂加载。

## 提交记录

- commit-id：9a339c6
- 提交信息：`perf(learn): 首屏非必需请求延迟加载与运行期配置不阻塞解析 [ai-generated]`
