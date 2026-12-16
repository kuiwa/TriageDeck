# ADR-0070 移除识别开关与红迹兜底、一次性识别/总结前置条件与识别统计入口

- 状态：已实施
- 日期：2026-12-16
- 影响：`:learn`（`LearnAnalysisService`、`LearnTaskService`、`LearnSummaryService`、`DeepSeekOcrClient`、`OcrMarkupParser`、`QuestionBlockGrouper`）、前端 `LearnApp`/`AnnotationCanvas`、OpenAPI/契约、Compose 配置

## 背景

任务 #119、#121、#122、#126：
- 「识别调用大模型」「红迹兜底」开关已无使用价值；红迹规则在前后端都应删除。
- 模型名称不应展示给用户。
- 识别必须一次完成：整任务识别一次、单页识别一次；未识别时不可生成总结，全部页面识别完成后才能生成总结，否则提示还有页面未识别。
- 识别统计移出任务抽屉，放到顶部任务栏并增加显示/隐藏开关。

## 决策

1. 删除 `RedInkDetector`、`AnnotationMerger` 及其测试与配置项（`LearnProperties.RedInk`、application.yaml `red-ink`、compose `LEARN_RED_INK_ENABLED/MAX_EDGE`）。
2. `LearnAnalysisService` 管线固定为：DeepSeek OCR 生成全部题块（默认 CORRECT，完整题目含选项）→ 已配置视觉模型逐题块裁剪判定；未配置模型时保留 OCR 题块。诊断 red 字段写 0/`[]` 并从前端视图移除。
3. 任务 analyze 接口只保留 `modelId` 与 `purpose`；`useModel`/`useRedInk` 参数移除。`purpose` 支持 `rich_layout_recognition`（默认）与 `text_recognition` 前端可切换对比。
4. 一次性识别：`analysisCount >= 1` 或任一图片 `analyzed_at` 非空时整任务识别返回 409；单页已识别返回 409；`canAnalyze` 仅 `PENDING(analysisCount=0)` 或 `FAILED` 为 true。
5. `LearnSummaryService` 要求所有图片 `analyzed_at` 非空否则 400「还有页面尚未识别，全部识别后才能生成总结」；前端总结按钮同样禁用并提示未识别页数。
6. 前端移除模型选择器与模型名称显示；将识别统计（TP/FN/FP/Total/Recall/Precision/Accuracy）放顶部任务栏，开关状态持久化 localStorage。

## 测试计划

- `LearnTaskServiceTest`：只允许 PENDING 或 FAILED 任务识别一次。
- `OcrMarkupParserTest` / `QuestionBlockGrouperTest` / `DeepSeekOcrClientTest` 回归。
- `./gradlew :learn:test --offline`、`npm run typecheck && npm run build`。

## 替代方案

- 保留红迹作为可选开关：需求明确无用且要求后端删除，不采用。
- 多次识别允许覆盖：会产生重复配额与误操作，不采用。

## 后果

- 正面：识别行为确定、减少无效开关与红迹误判，总结前置条件明确。
- 负面：无法重新识别已完成任务（除失败任务外），需要重新上传。

## 提交记录

- commit-id：`5af340f`（PR #106 squash）；测试竞态修复 `8700719`（PR #107）
- 提交信息：`T48-126(learn): 教材档案联动、OCR 完整题目与交互打印修复 (#106)`
