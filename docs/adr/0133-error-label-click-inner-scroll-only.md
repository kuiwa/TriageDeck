# ADR-0133 点击错题标签定位只滚动图片内视口

- 状态：已实施
- 日期：2026-12-22
- 影响：`AnnotationCanvas.tsx`

## 背景

ADR-0132 在跳转定位时会先滚动外层抽屉（或窗口）使图片视图贴近顶部。用户反馈：
点击错题标签定位时，不应移动图片外面的页面/抽屉视图，只应在图片视口内滚动定位。

## 决策

- `pick(annotation, scroll = true, scrollOuter = true)` 增加外层滚动开关；
  `pendingRevealOuterRef` 记录本次定位是否滚动外层。
- `scrollAnnotationIntoView(annotationId, scrollOuter)` 仅在 `scrollOuter` 为真时执行抽屉/窗口滚动；
  内层图片视口滚动定位逻辑保持不变。
- 错题列表标签点击使用 `pick(annotation, true, false)`：只移动图片内的定位；
  「上一个 / 下一个」以及保存后自动跳转下一个错误仍保持 `scrollOuter = true`。

## 契约/代码改动清单

- `frontend/src/learn/components/AnnotationCanvas.tsx`

## 测试计划

- `cd frontend && npm run build`
- 手动验证：点击错题标签时外层抽屉不滚动，仅图片视口滚到对应错题框；上一个/下一个跳转仍会把图片视图滚入可见区域。

## 后果

- 正面：点击标签定位不打断用户当前浏览位置，符合移动端使用习惯。
- 负面：若图片视图本身在视口外，点击标签后需要用户自行滚到图片区域（与需求一致）。

## 提交记录

- commit-id：719db20
- 提交信息：`fix(learn): 点击错题标签定位时仅滚动图片内视口 [ai-generated]`
