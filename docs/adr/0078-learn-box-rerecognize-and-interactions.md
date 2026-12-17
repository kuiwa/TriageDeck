# ADR-0078 重新识别标记框文字与作业/阶段交互调整

- 状态：已实施
- 日期：2026-12-17
- 影响：`V18`、`LearnAnnotationView`/Controller/Service/Analysis/Cropper、`LearnApp`、`AnnotationCanvas`、`learn.css`、`api.ts`、契约/OpenAPI/schema

## 背景

任务 #153、#154、#149：
- 作业详情编辑框需支持点击编辑框外任意区域关闭，有未保存修改时确认是否保存；点击当前错题页码切换图片与错题标签显隐。
- 阶段汇总生成区改为按钮 + 弹窗，并记录上次时间窗口自动填充。
- 上传图片后不再显示「排队中」和进度条，仅识别中显示；手动调整标记框后错题集题目文本不更新，需提供 OCR 重新识别入口，并支持多框拼图一次 OCR 降低消耗。

## 决策

1. **box_edited 字段**：新增 `V18__learn_annotation_box_edited.sql`，`learn_annotation` 增加 `box_edited boolean not null default false`；`updateAnnotation` 在坐标变化时置 true；OCR 重新识别成功后置 false。
2. **仅 OCR 重新识别**：后端只调用 `DeepSeekOcrClient`（不调用视觉模型）；按框裁剪后识别文本写入 `editedQuestionText` 并置 `activeVersion=EDITED`（原始 `questionText` 保留）；OCR 未配置/为空/失败返回 400 或逐项失败消息，保持原文本由用户手动修改。
3. **多框拼图一次 OCR**：`LearnImageCropper.compose` 将多个裁剪小图统一宽度、纵向拼接并加入 24px 分隔带；单次最多 8 个框、总高 ≤5000px；OCR 返回 blocks 按中心 y 归属回各框并按 y/x 拼接；若 OCR 只返回纯文本无坐标 blocks 则逐框降级。前端批量超过 8 个时自动分批。
4. **接口**：`POST /api/learn/tasks/{taskId}/annotations/{annotationId}/recognize-box`（单框可选未保存坐标）与 `POST /api/learn/tasks/{taskId}/annotations/recognize-boxes`（批量 1..8 个，返回逐项结果）。
5. **前端交互**：
   - 编辑浮层外任意 `pointerdown` 关闭编辑框；有未保存修改弹确认框询问是否保存；点击表单内部不关闭。
   - 点击当前页码切换图片与错题标签列表显隐，切换其他页恢复显示。
   - 编辑浮层增加「重新识别此框」；「更多操作」增加「重新识别手动修改框（N）」。
   - 上传后 `PENDING` 不显示排队/进度条，仅 `ANALYZING` 显示进度并轮询。
   - 阶段汇总生成卡片改为顶部按钮 + 弹窗；时间窗口持久化到 `localStorage`（`triagedeck.learn.stageWindow`），再次打开自动填充。

## 契约/代码改动清单

- `app/src/main/resources/db/migration/V18__learn_annotation_box_edited.sql`。
- `LearnAnnotationView`（新增 `boxEdited`）、`LearnTaskRepository`（查询/更新 `box_edited`、`updateAnnotationRecognizedText`）。
- `LearnImageCropper`（`compose` 及 `Piece/Region/CompositeImage`）、`LearnAnalysisService#recognizeBoxes`、`LearnTaskService#recognizeBox/recognizeBoxes`、`LearnAnnotationController`、新增 `LearnBoxOverrideRequest`/`LearnBoxRecognizeRequest`/`LearnBoxRecognizeView`。
- `frontend/src/learn/LearnApp.tsx`、`components/AnnotationCanvas.tsx`、`api.ts`、`learn.css`。
- `docs/02b-contract.md`、`docs/api/openapi.yaml`、`frontend/src/shared/api/schema.d.ts`。
- 测试：`LearnImageCropperTest`（拼图）、`LearnSqlIT`（box_edited 与识别文本写入）。

## 测试计划

- `cd frontend && npm run build`。
- `./gradlew :learn:test`。
- 人工检查：编辑框外点击关闭/保存确认、页码切换、上传后无进度条、重新识别单框与批量、阶段汇总弹窗与时间窗口回填。

## 替代方案

- 视觉模型重新识别：成本更高且只做文字提取，OCR 足够；不采用。
- 每次改框自动重新识别：延迟、费用与覆盖手工修订风险高；不采用。
- 批量不新增字段而靠前端选择：无法持久识别手动改框；已确认新增 `box_edited`。

## 后果

- 正面：手动改框后可低成本用 OCR 刷新题目文本；批量减少 OCR 次数；作业详情交互更符合直觉。
- 负面：拼图 OCR 依赖返回坐标 blocks，极端情况下会降级为逐框调用；识别失败需用户手动编辑。

## 提交记录

- commit-id：`275392c`
- 提交信息：`T149/153/154(learn): 标记框 OCR 重新识别与作业/阶段交互调整`
