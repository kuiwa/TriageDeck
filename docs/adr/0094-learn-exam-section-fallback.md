# ADR-0094 学习中心：大题保底题目与题号答案补全

- 状态：已实施
- 日期：2026-12-18
- 影响：`learn` 结构化试卷文档切分、跨页合并、前端完整试卷/全题集/错题集展示
- 依据：任务 #173–#177（enhance / bugfix）

## 背景

任务 167/171 的分层切分在真实试卷上出现以下问题：
- `(0) 4.` 这类手写符号被当作 `(0)` 题号，出现「第 0 题」；
- 听力图片题答案行 `6. C 7. A` / `9. B 10. E` 被当作共享资料，只有 `8. D` 成了小题；
- 第五大题完成短文、第六大题补全对话（跨页）没有显式题干/选项题号，整道大题没有小题；
- 第七大题完形填空若没有 `(A)36.` 选项行，整道大题也没有小题，导致题集、错题集无题可标。

## 决策

1. **大题保底原则（任务 173）**：每个非 `part` 大题至少有一个题目；大题标题与题目之前的资料作为共享上下文保留在
   `shared`（标记只标题目，不标共享上下文；但题集展示题目时始终带上下文）。
2. **无题大题整题合成**：没有显式题目的大题整道作为一个整题（不拆题号）：
   - 有答案行/答案表（如 `26. C 27. A ...`、`61. them` 表格、`76. talk about ...`）时，题目 blocks 为逐条「题号 + 答案」，
     题号大题范围（如 `26-30`、`31-35`、`61-70`、`76-80`）；答案来源块从 `shared` 移除，避免重复，其余上下文保留；
   - 无答案但短文含连续空格题号（如 `36`…`45`）时，整题题号为该范围，blocks 提示见大题资料；
   - 均无时生成占位整题（题号为空），保证大题不少于一题。
3. **已有题大题补缺**：解析 `shared` 中答案行/答案表/成对编号答案，若题号未出现在已有小题中（如已有 `8`，缺 `6/7/9/10`），
   按「题号.答案」补成独立小题并按题号排序；已消费的答案来源块从 `shared` 移除。
4. **跨页续接（任务 176）**：`ExamDocumentMerger` 除合并下一页匿名 section 外，若下一页页首 `intro` 是上一大题的续写
   （对话行、裸题号如 `32.`、听力提示等），把 `intro` 并入上一大题 `shared` 并更新 `pageEnd`，清空该页 `intro`；
   连续空页场景保留最后一个非空 section 作为续接目标（阅读理解多页共享同一大题）。
5. **`(0)` 手写前缀**：`ExamStructureBuilder.QUESTION_START` 将 `(0)/(O)` 纳入手写标记前缀，题号取后续真实数字（`4`）。
6. 规范化在 `LearnExamService.loadDocument` 读取时执行（`ExamDocumentMerger.merge` 之后 `ExamSectionNormalizer.normalize`），
   最后统一用 `ExamDocumentIds.assignIds` 补齐确定性 ID；不新增 DDL。

## 契约/代码改动清单

- 后端：`ExamSectionNormalizer`（新）、`ExamDocumentMerger`（intro 续接/跨页链）、`ExamStructureBuilder`（`(0)` 前缀）、
  `LearnExamService`（loadDocument 接入规范化与 ID）
- 前端：复用现有结构化视图（`ExamDocumentView`），无需接口/类型变更
- 文档：本 ADR、ADR-0093、`docs/ai-log/T173-177.md`、`docs/plan/learn-exam-restore.md`
- 测试：`ExamSectionNormalizerTest`（新：补缺 6/7/9/10、完成短文整题、补全对话跨页整题、完形填空连续题号、答案表）、
  `ExamStructureBuilderTest`（`(0) 4.`）

## 测试计划

- `./gradlew :learn:test`
- `python3 .github/skills/local-pipeline-test/scripts/run_master_pipeline_test.py`
- `cd frontend && npm run build`

## 替代方案

- 把无题大题按题号拆成多个小题：与「整道大题作为一个整题」的选择不符，且短文/对话跨页难以稳定拆分，拒绝。
- 在 OCR 阶段修补题号：规则层可稳定处理，OCR 原文应保持不动，拒绝。

## 后果

- 正面：每个大题均有题目可选可标；答案行/答案表/跨页续写不再丢失；题集始终带大题上下文。
- 负面：整题合成的题目 `blocks` 仅显示题号+答案，题目原文在 `shared` 上下文中（合成块继承大题资料的几何坐标，保证错题标注能按几何绑定，修复错题集为空）；规范化在读取时进行，
  合成题目的移除/编辑等操作未持久化到 `document_json`（已有题目的操作不受影响）。

## 提交记录

- commit-id：（待回填）
- 提交信息：`T173-177(learn): 大题保底题目与题号答案补全`
