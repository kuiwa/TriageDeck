# ADR-0053 OCR 题型启发式、识别管线重排、红迹兜底与统计

- 状态：已实施（仓库侧）
- 日期：2026-12-15
- 影响：`:learn`（`QuestionBlockGrouper`、`LearnAnalysisService`、`LearnTaskService`、任务 DTO）、
  前端学习中心（`AnnotationCanvas`、`LearnApp`、`api.ts`、`learn.css`）、契约/OpenAPI/生成类型
- 依赖：ADR-0050（红迹/OCR）、ADR-0052（题目状态与筛选）

## 背景

- DeepSeek OCR 只返回文本与坐标，不输出题型；旧实现只按单块关键词判断，题型识别率低。
- #76：只靠红迹标注找不到错题，且识别后「正确」题块为 0；希望先 OCR 标记全部题目（默认正确），
  用大模型逐题块（成本已可接受）一次判断题型与错题，最后红迹兜底（只改判已有题块）。
- #77：`第 N 张` 标签显示当前页错题数量。
- #78：任务面板显示统计，追踪调整是否有效（错题标记率、标记错误率等），可隐藏。
- #75：详情页显示错题识别进度。

## 决策

### 1. 题型启发式（无模型时）
- `QuestionBlockGrouper`：按 y 顺序识别分区标题（`一、选择题`、`填空题`、`判断`、`计算`、`解决问题`、
  `阅读理解`、`作文` 等）并沿用到后续题块，直到下一个分区标题；分区标题本身不生成题块。
- 题块内关键词 + 结构特征：≥2 个 A/B/C/D 选项 → 选择；`____`/空括号 → 填空；`√/×`、判断 → 其他
  （字典暂无「判断题」，不新增 DDL）；计算/解方程/竖式/脱式/口算 → 计算；其余按关键词。
- 优先级：题块显式关键词 > 分区标题 > 结构特征 > 未分类。

### 2. 管线重排（#76）
- OCR 题块**统一先建为 CORRECT**（标签「题目」，题型来自启发式，默认隐藏）。
- `useModel` 默认改为 **true**（仍可手动关闭）：逐题块裁剪小图（≤768，含内边距）调用视觉模型，
  一次返回 `wrong/questionType/errorType/label/stem/confidence`；`wrong=true` → WRONG，题型覆盖启发式。
  不再另设文本模型题型分类开关（避免重复调用）。
- **红迹兜底**：不再由红迹簇直接生成错题框（修复「正确标记为 0」）；只对已存在题块判断：
  选择题看题块上 45% 区域（前 1–2 行）的红迹/红叉，其它题型看题块内红迹，命中才 CORRECT→WRONG。
  OCR 完全为空时才退化为红迹簇生成 WRONG 候选，并写 `learn_ocr_unavailable_red_fallback` 日志。
  红迹统计将用于评估后续是否移除。

### 3. 统计与展示（#77/#78/#75）
- `LearnTaskView.stats`（`LearnTaskStatsView`，由当前标注实时计算，不新增表）：
  `total/wrong/correct/autoWrong/manualWrong/falsePositive/markRate/falsePositiveRate/avgConfidence`；
  `markRate = autoWrong / wrong`，`falsePositive = MANUAL 且 CORRECT`（自动标错后人工改回），
  `falsePositiveRate = falsePositive / wrong`。
- 详情页显示「识别统计」折叠区（可取消勾选隐藏，localStorage 记住）；`第 N 张` 标签显示 `· 错 N`；
  `ANALYZING/PENDING` 时详情页显示进度条与百分比。

## 契约/代码清单

| 文件 | 改动 |
|---|---|
| `learn/.../service/QuestionBlockGrouper.java` | 题型升级：分区标题传递与结构特征 |
| `learn/.../service/LearnAnalysisService.java` | OCR 全部 CORRECT → 模型逐块 → 红迹兜底；日志 |
| `learn/.../api/LearnTaskStatsView.java`、`LearnTaskView.java` `LearnTaskService.java`、`LearnTaskController.java` | 统计字段、`useModel` 默认 true |
| `frontend/src/learn/LearnApp.tsx`、`api.ts`、`components/AnnotationCanvas.tsx`、`learn.css` | 统计面板、进度、标签错题数、默认开启模型 |
| `docs/02b-contract.md`、`docs/api/openapi.yaml`、`schema.d.ts` | 契约同步 |

## 测试计划

- `QuestionBlockGrouperTest`：分区标题传递、A/B/C/D、下划线、√×、关键词。
- `LearnTaskStatsTest`：标记率/错误率/平均置信度、空数据为 0。
- `./gradlew build`、`:learn:test`、`npm run typecheck`、`npm run build`。

## 替代方案

- 单独用文本模型做题型分类：逐块模型已同时返回题型与错因，再调一次属重复开销，取消。
- 红迹直接生成候选框：会与多行红字混淆并把大量题块覆盖为错题，导致 CORRECT 为 0，改为兜底改判。
- 增加「判断题」字典项：需 V11 DDL 变更，先归「其他」，待后续单独批准。

## 后果

- 正面：识别后「正确」题块恢复；每道题有默认标注，可按需一键标错；题型识别率提高；
  统计能量化调整效果；发现 OCR 空/红迹兜底情况有日志可查。
- 负面：逐块模型调用次数随题块数增长（单张小图成本低）；红迹兜底对非红笔批改仍有局限；
  无 OCR 时退化为纯红迹候选。

## 提交记录

- commit-id：`c290ec6`（功能）；squash 合并 `60c91143`（PR #91）
- 提交信息：`T75-78(learn): OCR 题型启发式、管线重排、红迹兜底与统计`
- 生产：CI 与 CD 成功；线上 `learn.kevivian.com` 资源 `learn-QVBP3ANn.js` / `learn-DBo6QlqI.css`，首页 200、健康端点 200
