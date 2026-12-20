# ADR-0103 学习中心：单任务图片上限调整为 14 张

- 状态：已实施
- 日期：2026-12-20
- 影响：`LearnProperties`、`application.yaml`、前端上传逻辑、契约/OpenAPI/文档

## 背景

单任务图片上限原为 9 张，导致上传第 10 页起被拒或部分页面无法显示；用户期望上限为 14 张，并在一次选择超过上限时给出提醒，所有已上传图片都应显示。

## 决策

1. 后端默认 `app.learn.max-images-per-task` 由 9 改为 14（`LearnProperties` 与 `application.yaml` 默认值）。
2. 前端上传前计算剩余额度 `14 - max(imageCount, images.length)`：已满时直接提示；一次选择超过剩余额度时提示「当前已有 X 张，本次仅上传前 Y 张」并只上传可用额度；
   上传后重置 file input 以支持重复选择；后端超限错误带明确消息，上传响应解析 `message` 展示给用户；添加作业弹窗表单改为竖向排列。
3. 页面展示与页签按全部图片数组渲染，无数量截断。

## 契约/代码改动清单

- 后端：`LearnProperties`、`app/src/main/resources/application.yaml`
- 前端：`LearnApp.tsx`（upload 限额与提示）
- 文档：`docs/02b-contract.md`、`docs/api/openapi.yaml`、`docs/ops/learn-image-and-cost.md`

## 测试计划

- `./gradlew :learn:test`
- `cd frontend && npm run build`

## 后果

- 正面：支持最多 14 页试卷，超限有明确提示，页签显示全部图片。
- 负面：暂不限制单张以外的其他资源（与原来一致）。

## 提交记录

- commit-id：（待回填）
- 提交信息：`fix(learn): 单任务图片上限调整为14张并提示`
