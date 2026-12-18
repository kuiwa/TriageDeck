# ADR-0088 试卷分层拆分（部分/大题/资料/小题）与跨页大题组合

- 状态：已实施（待提交）
- 日期：2026-12-18
- 影响：`learn` 结构化试卷文档、OCR 阅读顺序、前端完整试卷/全题集视图
- 依据：任务 167（`.local/prompt_1218.md`，任务 `5915a4ac-0bb2-4962-b28b-d59b6c87bfed`）

## 背景

任务 167 反馈完整试卷拆分有问题：每个大题没有单独拆分，被归入上面的小题；大题/资料与小题混在一起。
以 `5915a4ac` 为例：
- 第七大题（完形填空）的 `(A)36. A. full` 等行被切为小题，但 B./C. 选项列被排到整页末尾，全部并入最后一题；
- 对话 `A: 32` / `B: 33` 被当作题号；
- `31. D 32. B ...` 答案行在部分场景未被识别为资料；
- 第二/三大题资料与题目归属不清；第六大题 page2→page3 跨页无法组合；
- 空正文 `list` 容器跨越 0.75–0.97 导致整页行聚类合并。

## 决策

1. **分层模型（仅新增字段，向后兼容）**
   - `ExamSection` 增加 `id`、`kind`（`part` 部分标题 / `section` 大题）、`partTitle`、`pageStart`/`pageEnd`、`shared` 保留为资料；
   - `ExamQuestion` 增加 `id`；`ExamDocument.CURRENT_VERSION = 3`；旧文档缺字段读取时默认补空。
2. **分层切分（`ExamStructureBuilder`）**
   - 第一层：`title` 类型的「第X部分」记为 `kind=part`；「一、二、…」为 `kind=section` 大题边界。
   - 答案行：`isAnswerLine` 要求 ≥2 组「数字 + 选项字母」；答案行与 `听第N段` 归入大题 `shared`。
   - 题号：排除对话行（`A: 32`/`B: 33`）、裸数字（`32.` 仅题号无内容）与答案行；
     支持 `(○) 4.` 手写符号；同行选项（same row）判为当前题选项。
   - 右侧列选项：通过同行 `y` 容差/当前题归属聚合回对应小题；表格在题底附近归入小题，否则归入大题资料。
3. **阅读顺序（`OcrReadingOrder`）**：忽略空正文容器块（`list`/`title` 等），避免大容器把整页合并成一行；
   同行选项仍按 x 排序。
4. **跨页组合（`ExamDocumentMerger`）**：读取多页文档时，若下一页开头为无标题的匿名 section，且上一页最后为大题，
   则合并资料与小题并更新 `pageEnd`；`LearnExamService.loadDocument` 调用。
5. **前端（`ExamDocumentView`）**：按「part → section → materials → questions」分层渲染；part 仅完整试卷显示，
   大题的 `shared` 以 `exam-materials` 独立区块展示，不与小题混排；`kept` 模式保留共享材料大题逻辑不变。
6. 契约/OpenAPI/schema 同步 `ExamSection` 新字段。

## 契约/代码改动清单

- 后端：`ExamDocument`、`ExamStructureBuilder`、`ExamDocumentIds`、`OcrReadingOrder`、`ExamDocumentMerger`（新）、`LearnExamService`
- 前端：`frontend/src/learn/api.ts`、`frontend/src/learn/components/ExamDocumentView.tsx`、`frontend/src/learn/learn.css`、
  `frontend/src/shared/api/schema.d.ts`
- 文档：`docs/02b-contract.md`、`docs/api/openapi.yaml`、`docs/adr/0088-learn-exam-layered-sections.md`、`docs/plan/learn-exam-restore.md`
- 测试：`ExamStructureBuilderTest`（分层/答案行/对话/完形选项/跨页）

## 测试计划

- `./gradlew :learn:test`、`./gradlew test --no-daemon`、`cd frontend && npm run build`
- 本地核对任务 `5915a4ac`：部分/大题标题独立，第五/六/七大题资料独立，完形填空 36–45 选项归属正确。

## 替代方案

- 仅调题号正则：无法解决资料/小题分层与跨页组合。
- 重构 `ExamDocument` 为嵌套树：破坏旧文档兼容且改动大；采用仅新增字段方式。

## 后果

- 正面：大题/资料/小题分层清晰，答案行/对话不再误切，右侧选项列正确归属，跨页大题可组合。
- 负面：文档版本升到 3；旧文档读取缺新字段时按默认值降级，重新识别后可获得分层结果。

## 提交记录

- commit-id：`b967151`
- 提交信息：`T167(learn): 试卷分层拆分（部分/大题/资料/小题）与跨页组合`
