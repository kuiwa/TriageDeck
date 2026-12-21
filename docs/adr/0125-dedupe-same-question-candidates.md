# ADR-0125 同页候选按题号 + 位置去重（修复同一道题被多次标错）

- 状态：已实施
- 日期：2026-12-21
- 影响：新增 `QuestionCandidateDeduper`；`LearnAnalysisService.analyze` / `analyzeSingleImage` 入库前去重

## 背景

识别后同一道题常出现多个错题标记（例如「第41题」「第36题」「第38题」各被标 2~3 次）。线上查库（多份任务）确认这些标记题号相同但坐标不同，
往往垂直相邻或部分重叠（如 `第41题` 一条 y=0.864 覆盖「40/41」、另一条 y=0.885 只覆盖「41」）。
原因并非提示词，而是代码侧缺少同页去重：
1. OCR 题块/模型可能对同一题产出多个位置不同的候选框（OCR 重复行、跨行分组、视觉模型把相邻行的批改痕迹判成同一题）；
2. `ModelAnnotationParser` 仅对整页模型输出按「框重叠（IoU≥0.6 / 包含≥0.8）」去重，覆盖不到题号相同但坐标偏移的候选；
3. 逐框判定（OCR 候选路径）没有题号去重，每个候选单独判定后都会入库。

## 决策

新增 `QuestionCandidateDeduper`，在 `analyze()` 跨页合并后与 `analyzeSingleImage()` 入库前对每页候选去重：
- 题号提取：优先从 label 提取 `第N题` / `第N空`（支持 `第36、37题` 多题号）；label 无题号时取 `stem`/`questionText` 首行行首题号（如 `(B)41.`）；
- 判重条件：两个候选共享题号且「水平重叠 + 垂直相邻/重叠」（相邻阈值 `NEAR_GAP=0.03`，水平重叠比例≥0.3），
  或框重叠且题目文本（去空白后）完全相同；
- 保留优先级：`WRONG` 优先于非 WRONG，其次置信度高优先，再取面积更小的框（更精确）；结果按 y、x 重新排序后再写标注。

## 契约/代码改动清单

- 后端：`learn/src/main/java/com/triagedeck/learn/service/QuestionCandidateDeduper.java`（新）；`LearnAnalysisService` 调用去重
- 测试：`QuestionCandidateDeduperTest`（相邻同题号去重、WRONG 优先、远距离不误去重、多题号/首行题号解析）

## 测试计划

- `./gradlew :learn:test --tests '*QuestionCandidateDeduperTest*'`
- `python3 .github/skills/local-pipeline-test/scripts/run_master_pipeline_test.py`
- 手动验证：重新识别一份曾出现重复标记的试卷，同一题号只保留一个错题标记。

## 后果

- 正面：同一题号的重复标记在入库前合并，减少重复框与重复识别；识别后题集/错题数更准确。
- 负面：不同大题恰好复用相同题号且位置相邻时可能被误合并（极少见，位置相邻条件已限制）。

## 提交记录

- commit-id：a4c1abe
- 提交信息：`fix(learn): 同一题号的相邻重复候选去重 [ai-generated]`
