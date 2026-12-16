# ADR-0063 历史作业只显示错题数量与创建时间

- 状态：已实施
- 日期：2026-12-16
- 影响：前端 `frontend/src/learn/LearnApp.tsx`
- 关联：ADR-0061

## 背景

#107：历史作业显示 `annotations.length`（包含 CORRECT/DELETED 标注，数量误导）和做题日期/创建时间混排，用户希望只显示错误标记数量与创建时间。

## 决策

- 列表项第二行改为 `创建于 {createdAt} · 图片数 · {WRONG 标注数} 道错题`。
- 错题数只统计 `status === "WRONG"`，排除 `CORRECT` 与 `DELETED`。
- 不改后端接口与 DDL；列表项仍保留状态标签与学科标签（见 ADR-0065）。

## 契约/代码改动清单

- 前端：`frontend/src/learn/LearnApp.tsx`（新增 `wrongCountOf` 辅助）。

## 测试计划

- `npm run typecheck && npm run build`；手工核对含 CORRECT/DELETED 的任务只显示 WRONG 数量。

## 替代方案

- 后端新增 `wrongCount` 字段：当前任务详情已包含标注，前端计算即可，不采用。

## 后果

- 正面：列表信息更聚焦、不再被删除/正确标注污染。
- 负面：列表需依赖已加载的详情 annotations（现有加载方式不变）。

## 提交记录

- commit-id：d3940e4（本批次统一提交）
- 提交信息：`T107(learn): 历史作业只显示错题数与创建时间`
