# ADR-0054 OCR 管线诊断、单图识别、红迹开关与统计修复

- 状态：已实施（仓库侧）
- 日期：2026-12-15
- 影响：`:learn`（`LearnAnalysisService`、`OcrMarkupParser`、`QuestionBlockGrouper`、`DeepSeekOcrClient`、`LearnTaskService`、`LearnTaskRepository`、`LearnTaskController`、统计 DTO）、
  Flyway `V11__learn_image_diagnostics.sql`、前端学习中心（`AnnotationCanvas`、`LearnApp`、`api.ts`、`learn.css`）、契约/OpenAPI/生成类型
- 依赖：ADR-0050（OCR/红迹）、ADR-0052（题目状态）、ADR-0053（管线与统计）

## 背景

- #78：识别后仍看不到「正确题目标记」，不确定是 OCR 没输出、解析丢块、分组截断、红迹覆盖还是落库删除。
  需要按层保留证据并让标记通过 WRONG/CORRECT 转换表达，而不是删除；统计增加遗漏比例。
- #80：需要回答「OCR 到底输出了什么、题块是否都还在、有没有被清理量」。
- #79：需要能勾选红迹开关，关闭红迹干扰后直接看纯 OCR 输出。
- #76：只能整任务识别，需要支持单张图片重新识别。
- #77：手动修改标注后识别统计不刷新。

## 决策

### 1. 分层诊断快照（#80）
- 新增 V11：`learn_task_image` 增加 `ocr_raw_text / ocr_marker_count / ocr_block_count /
  ocr_dropped_count / ocr_group_count / candidate_count / red_cluster_count /
  ocr_blocks_json / red_clusters_json / pipeline_note`。
- 每张图识别（含 OCR 空/失败/缺图）都写诊断快照，并打结构化日志
  `action=learn_pipeline_counts taskId= imageId= rawLen= markers= blocks= parserDropped= groups= invalid= headers= truncated= red= candidates= useModel= useRedInk= note=`。
- `OcrMarkupParser` 容错 ref/box 之间空白与单/双中括号，并返回 `markerCount/droppedCount`；
  `DeepSeekOcrClient.parseResponse` 保留 `rawText/pageCount/markerCount/droppedCount` 并记录 `action=learn_ocr_response`。
- `QuestionBlockGrouper` 新增 `groupWithStats`：报告 `inputBlocks/invalidDropped/sectionHeaders/truncated`；
  `MAX_BLOCKS` 由 40 提升到 200（超出记录截断，不再静默丢弃），移除 `buildCandidates` 的二次 40 条截断。
- 新增只读接口 `GET /api/learn/tasks/{taskId}/images/{imageId}/diagnostics`；前端可叠加显示 OCR 框（青色）、
  红迹簇（橙色）与诊断面板（各阶段数量 + OCR 原始文本预览）。

### 2. 标记不删除、按图替换（#78）
- OCR 题块统一先建为 `CORRECT`，模型逐块判定可改 `WRONG`，红迹兜底只把 `CORRECT` 改判 `WRONG`。
- 重分析按图片替换：只删除有候选结果图片的 `source=MODEL` 标注再插入；某图无候选时保留旧标注，
  避免一次 OCR 为空把整任务模型标注清空。手工标注始终保留。
- 前端默认筛选从「只看错误」改为「全部」，使 CORRECT 题块可见。

### 3. 红迹开关（#79）
- 后端 `POST .../analyze` 与单图接口支持 `useRedInk`（默认 `true`）；关闭后不检测/不应用红迹兜底，
  直接看到纯 OCR+模型输出。前端顶栏增加「红迹兜底」勾选并记住选择；画布叠加层另有「显示红迹」开关。

### 4. 单图识别（#76）
- 新增 `POST /api/learn/tasks/{taskId}/images/{imageId}/analyze?modelId&useModel&useRedInk`，
  仅重建该图模型标注；任务 ANALYZING 时返回 409。
- 标注工具栏增加「识别本张」按钮，只重新识别当前页。

### 5. 统计刷新与遗漏比例（#77/#78）
- `LearnTaskStatsView` 增加 `ocrMarkerCount/ocrBlockCount/ocrGroupCount/candidateCount/droppedCount/missedRate`；
  `missedRate = droppedCount / (ocrGroupCount + droppedCount)`，用于区分 OCR 丢块与后续环节丢弃。
- 前端 `computeTaskStats(annotations, base)` 按当前标注实时重算人工统计，手动切换 WRONG/CORRECT 后立即反映；
  OCR 阶段计数取服务端诊断汇总。

## 契约/代码清单

| 文件 | 改动 |
|---|---|
| `app/src/main/resources/db/migration/V11__learn_image_diagnostics.sql` | 新增诊断列 |
| `learn/.../service/LearnAnalysisService.java` | 诊断写入与日志、按图替换、单图识别、`useRedInk` |
| `learn/.../service/OcrMarkupParser.java`、`QuestionBlockGrouper.java`、`DeepSeekOcrClient.java` | 解析容错与计数、分组统计与上限 200、原始响应保留 |
| `learn/.../repo/LearnTaskRepository.java`、`LearnTaskService.java`、`LearnTaskController.java` | 诊断读写、单图删除/识别接口、统计扩展 |
| `learn/.../api/LearnTaskStatsView.java`、`LearnImageDiagnosticsView.java` | DTO |
| `frontend/src/learn/{LearnApp.tsx,api.ts,components/AnnotationCanvas.tsx,learn.css}` | 单图识别、红迹/OCR 叠加、诊断面板、默认全部筛选、实时统计 |
| `docs/02b-contract.md`、`docs/api/openapi.yaml`、`frontend/src/shared/api/schema.d.ts`、`docs/db/schema-v1.md`、`docs/traceability.md` | 契约与生成类型 |

## 测试计划

- `OcrMarkupParserTest`：容错格式、marker/dropped 计数、无匹配时计数。
- `QuestionBlockGrouperTest`：统计分区标题/非法块、45 块不截断。
- `LearnTaskStatsTest`：诊断汇总与 `missedRate`。
- `DeepSeekOcrClientTest`：`parseResponse` 保留原始文本与计数。
- `LearnSqlIT`：单图删除 MODEL 标注、诊断读写与任务汇总。
- `./gradlew :learn:test`、`./gradlew build`、`npm run typecheck`、`npm run build`。

## 替代方案

- 用日志代替落库：日志无法在前端关联图片查看，且重启/轮转丢失；诊断列体积可控（原始文本限 20000 字、块 JSON 单页几十 KB）。
- 只把 MAX_BLOCKS 调大不记统计：无法区分「OCR 丢块」与「分组截断」，因此同时保留计数与 `missedRate`。
- 在重分析时总是清空旧模型标注：会再次造成「识别一次失败就全部消失」，改为按图替换、无候选保留。

## 后果

- 正面：每层数量与原始文本可查，能明确区分 OCR/解析/分组/红迹/落库问题；正确题块默认可见；单图重识别与红迹开关降低排查成本；统计随手动修改实时更新。
- 负面：诊断列增加每图少量存储；`MAX_BLOCKS=200` 可能增加单页逐块模型调用次数（极端大量题块时），由模型开关与截断计数兜底。

## 提交记录

- commit-id：`a8dcc82`（功能）；squash 合并 `cae949e7`（PR #93）
- 提交信息：`T76-80(learn): OCR 管线诊断、单图识别、红迹开关与统计修复`
- 验证：`./gradlew :learn:test`（157 tests，含新增解析/分组/统计/OCR 客户端测试；LearnSqlIT 本机无 Docker 时按既有约定跳过）；
  `npm run typecheck`、`npm run build` 通过；`/api/learn/...` 契约与 `schema.d.ts` 已同步。
- 生产：CI 与 CD 成功；线上 `learn.kevivian.com` 资源 `learn-O06SWEt5.js` / `learn-BWtESwjc.css`（首页 200、健康端点 200）
