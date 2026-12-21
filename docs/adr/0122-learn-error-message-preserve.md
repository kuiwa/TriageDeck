# ADR-0122 learn 接口错误透传具体原因（修复界面只显示 VALIDATION_FAILED）

- 状态：已实施
- 日期：2026-12-21
- 影响：`LearnExceptionHandler`、`frontend/src/learn/api.ts`、`frontend/src/learn/LearnApp.tsx`、`AnnotationCanvas.tsx`、`ExamDocumentView.tsx`

## 背景

学习中心偶发顶部红色提示 `VALIDATION_FAILED`。线上 nginx 日志定位到来源：
`POST /api/learn/tasks/{taskId}/annotations/{annotationId}/recognize-box?purpose=...` 返回 400（「重新识别」按钮），
业务上是 OCR 没识别出该框文字（`ResponseStatusException(400, "未能识别该框文字，请手动修改题目")`），属于预期失败；
但界面只显示 `VALIDATION_FAILED`，用户不知道原因。

根因：
1. `learn` 模块只有 `@ExceptionHandler` 兜底参数校验错误，未处理 `ResponseStatusException`，异常进入 `/error` 后由 `ApiErrorController`
   按状态码统一映射为通用 `VALIDATION_FAILED` + `请求参数不合法`，`reason` 丢失；
2. 前端各处 `props.onError(e instanceof Error ? e.message : String(e))` 直接展示错误码（`ApiRequestError.message === code`），没有使用 `serverMessage`。

## 决策

1. `LearnExceptionHandler` 新增处理 `ResponseStatusException`：状态码保留，`message` 优先使用 `reason`（非空时），否则回退 i18n 文案；
   `code` 与全局 `ApiErrorController` 保持同一映射（400→VALIDATION_FAILED、404→NOT_FOUND、409→ALREADY_CLEARED 等）。`InvalidRequest` 分支不变。
2. 前端 `api.ts` 新增 `learnErrorMessage(error)`：`ApiRequestError` 优先返回 `serverMessage`，否则返回 code；学习中心所有 `onError`
   展示（LearnApp/AnnotationCanvas/ExamDocumentView 及 `String(e)` 处）统一改用它。

## 契约/代码改动清单

- 后端：`learn/src/main/java/com/triagedeck/learn/api/LearnExceptionHandler.java`
- 前端：`frontend/src/learn/api.ts`（`learnErrorMessage`）、`LearnApp.tsx`、`AnnotationCanvas.tsx`、`ExamDocumentView.tsx`
- 测试：新增 `LearnExceptionHandlerTest`（reason 透传）

## 测试计划

- `./gradlew :learn:test --tests '*LearnExceptionHandlerTest*'`
- `python3 .github/skills/local-pipeline-test/scripts/run_master_pipeline_test.py`
- `cd frontend && npm run build`
- 手动验证：点击「重新识别」OCR 无结果时红色提示显示「未能识别该框文字，请手动修改题目」，不再显示 `VALIDATION_FAILED`。

## 后果

- 正面：所有 learn 接口的业务失败原因可见；OCR 重新识别失败属于正常提示而非不明错误。
- 负面：无。

## 提交记录

- commit-id：（待回填）
- 提交信息：`fix(learn): 错误响应透传具体原因并统一前端错误文案 [ai-generated]`
