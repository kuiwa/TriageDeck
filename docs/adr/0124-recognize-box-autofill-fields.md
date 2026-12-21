# ADR-0124 标记框重新识别后自动回填编辑框（题干/题型）

- 状态：已实施
- 日期：2026-12-21
- 影响：`LearnAnalysisService.BoxRecognition`/`Match`、`LearnTaskService.recognizeBox/recognizeBoxes`、`LearnTaskRepository.updateAnnotationRecognizedResult`、`frontend/src/learn/components/AnnotationCanvas.tsx`、契约 #71/#72

## 背景

ADR-0123 让「重新识别」按坐标匹配已保存的 OCR/试卷内容，接口返回 200 并写入了 `editedQuestionText`，但前端编辑框没有变化：
- 编辑框的「题干」绑定 `stem`，返回里 `stem` 为空（识别结果只写 `editedQuestionText`）；
- 匹配时没有带出题块的题型，`questionType` 不会更新；
- `recognizeSelected` 收到返回值后只清除了待保存框并刷新任务，没有把结果回写到本地表单状态。

## 决策

1. 匹配结果携带题型：`LearnAnalysisService.match` 返回 `Match(text, questionType)`（取命中题块的题型），`BoxRecognition` 增加 `questionType`。
2. 后端写入（`updateAnnotationRecognizedResult`）：写入 `edited_question_text`/`active_version=EDITED`/`box_edited=false`；
   仅当 `stem` 为空时填入匹配文字前 500 字；仅当 `question_type` 为空或「未分类」时填入匹配题型；不覆盖用户已填内容。
3. 前端 `recognizeSelected`：请求成功后同步更新编辑框本地状态——题干为空时填入返回值（`stem`，空则回退 `editedQuestionText`/`questionText`，截断 500 字）；
   题型为「未分类」或未改动时填入返回题型；`label`/`errorType`/`status`/`chapterId` 未改动时用返回值刷新。

## 契约/代码改动清单

- 后端：`LearnAnalysisService`（`BoxRecognition.questionType`、`Match`、`match`）、`LearnTaskService.recognizeBox/recognizeBoxes`、`LearnTaskRepository.updateAnnotationRecognizedResult`（旧 `updateAnnotationRecognizedText` 保留为兼容方法）
- 前端：`AnnotationCanvas.tsx`（`recognizeSelected` 自动回填编辑框）
- 文档：`docs/02b-contract.md` #71/#72
- 测试：`LearnAnalysisBoxMatchTest` 增加匹配题型用例

## 测试计划

- `./gradlew :learn:test --tests '*LearnAnalysisBoxMatchTest*'`
- `python3 .github/skills/local-pipeline-test/scripts/run_master_pipeline_test.py`
- `cd frontend && npm run build`
- 手动验证：已有标注框点击「重新识别」后编辑框题干与题型自动填充；已手动填写题干/题型时保持不变。

## 后果

- 正面：重新识别结果立即可见，无需再手动抄题干、选题型。
- 负面：题干最多写入 500 字（`stem` 列长度限制），完整题目仍在 `editedQuestionText`/试卷视图中。

## 提交记录

- commit-id：6502888
- 提交信息：`fix(learn): 重新识别后自动回填编辑框题干与题型 [ai-generated]`
