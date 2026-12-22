# ADR-0130 点击页码后自动滚动使页签置顶、图片在下

- 状态：已实施
- 日期：2026-12-22
- 影响：`AnnotationCanvas.tsx`

## 背景

作业详情抽屉内容较长，用户在移动端切换页码后，当前滚动位置往往停留在下方
或页签已滚出视口，需要手动上滑才能看到新页面图片，浏览不便。

## 决策

点击图片页码按钮切换页面（或从隐藏状态恢复显示）后，通过
`scrollPageTabsToTop()` 将滚动容器定位到 `.annotator-tabs` 顶部：
- 优先查找最近的 `.learn-drawer` 滚动容器，扣除吸顶的 `.learn-drawer-topbar`
  高度并留 8px 间距后平滑滚动；
- 不在抽屉内时回退为 `window.scrollTo` 并扣除 `.learn-header` 高度。
页签在视口上方、图片紧接其下，便于直接浏览。

## 契约/代码改动清单

- `frontend/src/learn/components/AnnotationCanvas.tsx`

## 测试计划

- `cd frontend && npm run build`
- 手动验证：移动端作业详情内点击其他页码/恢复显示图片后，页签栏自动滚动到视口顶部（抽屉顶栏下方），图片显示在下方。

## 后果

- 正面：切换页面后立即看到页签与图片，减少手动滚动。
- 负面：平滑滚动会在切换时产生一次视觉滚动动画。

## 提交记录

- commit-id：671cc12
- 提交信息：`feat(learn): 点击页码后自动将页签定位到顶部 [ai-generated]`
