# ADR-0142 错题集/全题集打印加载题目配图

- 状态：已实施
- 日期：2026-12-28
- 影响：`frontend/src/learn/api.ts`、`frontend/src/learn/components/ExamDocumentView.tsx`、`frontend/src/learn/LearnApp.tsx`
- 依赖：ADR-0135（移动端同步打印）、ADR-0111（题目树渲染性能）

## 背景

用户反馈：错题集与全题集打印时，题中配图无法加载，只有文字。

原因：
1. 题目配图必须带 Bearer 拉取 blob 再转 objectURL，`ExamImage` 一直以 `url=null` 起步、在 `useEffect` 中异步解析。
   ADR-0135 为解决移动端点击打印无反应，把 `window.print()` 改为 `flushSync` 后在用户手势调用栈内**同步**调用；
   此时打印根（portal 新挂载的树）里的 `ExamImage` 尚未执行 effect/微任务，打印快照全是「图片加载中…」占位。
2. 错题集批量打印（阶段汇总「打印整理结果」）在 `printReportWrongBook` 中拉完各任务文档就直接 `flushSync` + `window.print()`，
   打印根内的 `ExamDocumentView` 是全新挂载，配图同样异步解析。
3. 打印根里的 `<img>` 仍是 `loading="lazy" decoding="async"`，在打印媒体下不可靠。

## 决策

1. `api.ts` 新增：
   - `cachedExamAssetUrl(taskId, assetId)`：同步读取已解析的 objectURL；
   - `collectExamAssetIds(document)` / `preloadExamDocumentAssets(taskId, document)`：遍历页面装饰、导语、共享材料、题目块的图片 assetId 并预热缓存。
2. `ExamImage`：
   - 初始 state 用 `cachedExamAssetUrl` 同步取值，命中时首帧即渲染 `<img>`；
   - 新增 `eager` 属性，打印上下文使用 `loading="eager"`、`decoding="sync"`。
3. `ExamDocumentView`：
   - 文档变更即调用 `preloadExamDocumentAssets` 预热全部配图缓存；
   - 新增 `eagerImages` 属性供打印根（不走 `startPrint` 的错题集批量打印）强制 eager 加载；
   - `renderDocument → renderSection/renderQuestion → renderBlocks` 透传 `printable` 到 `ExamImage`。
4. `LearnApp.printReportWrongBook`：在 `flushSync` + `window.print()` 之前 `await preloadExamDocumentAssets(...)`，并给打印根里的 `ExamDocumentView` 传 `eagerImages`。
5. 保持 ADR-0135 的同步 `window.print()` 约束不变，不引入延迟打印。

## 契约/代码改动清单

- `frontend/src/learn/api.ts`：同步缓存查询、assetId 收集与预加载
- `frontend/src/learn/components/ExamDocumentView.tsx`：同步首帧、eager 属性、预加载 effect
- `frontend/src/learn/LearnApp.tsx`：错题集批量打印前预加载、eagerImages
- `docs/adr/0142-learn-print-images.md`：本 ADR

## 测试计划

- `cd frontend && npm run typecheck && npm run build`
- 手动：打开含配图的任务，进入错题集 → 打印整理结果，预览中题目配图可见；
- 手动：进入全题集 → 打印全部题目 / 打印所选，预览中题目配图可见；
- 移动端点击打印仍能弹出打印预览（ADR-0135 回归）。

## 替代方案

- 延迟 `window.print()` 等图片加载：破坏移动端用户手势约束（ADR-0135），不采用。
- 打印根复用屏上 DOM：结构差异大且会破坏隔离，不采用。

## 后果

- 正面：错题集/全题集打印包含题目配图；预加载在文档加载后后台完成，打印时同步命中缓存。
- 负面：打开题目文档时会提前拉取全部配图 blob（界面本来就会为可见题集加载，增量有限）；若用户在预加载完成前立刻打印，仍可能缺图。

## 提交记录

- commit-id：（待回填）
- 提交信息：`fix(learn): 修复错题集与全题集打印题目配图不加载 [ai-generated]`
