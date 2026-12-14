# ADR-0052 学习中心识别管线（红迹+OCR+可选逐块判定）、题目状态与界面增强

- 状态：已实施（仓库侧）
- 日期：2026-12-14
- 影响：`:learn`（分析管线、标注状态、做题日期、任务教材章节、自动章节关联、总结格式）、
  前端 `AnnotationCanvas`/`LearnApp`/`MarkdownView`/`learn.css`、`V10__learn_annotation_status_exam_date.sql`、
  `application.yaml`、契约/OpenAPI/生成类型
- 依赖：ADR-0049（识别幂等）、ADR-0050（绿迹/OCR/模型选择）、ADR-0051（查看/编辑、框修正、单元标签）

## 背景

任务 #68–#73 与用户补充要求：

- 错题识别改为「红迹 → OCR → 题块标记 → 模型逐块判定」以降低 token 与耗时；前端增加「识别调用大模型」开关，**默认关闭**；裁剪题块须保证完整。
- #68 给每道题一个默认标注框（含题干/题型，默认正确不显示，便于一键标错）。
- #68b 自动关联章节，且章节下拉只列当前教材（学科/出版社/版本）内容。
- #69 四角都可缩放；未选中标记时隐藏编辑框。
- #70 增加「全部/只看错误/只看正确/隐藏标记」查看原图。
- #71 识别后总结按钮恢复可用；美化知识点定位格式。
- #72 新建任务增加做题日期（默认当天）。
- #73 「编辑标注」按钮没有字（CSS 冲突）。

## 决策

### 1. 识别管线（#52 配套）
- 默认 `useModel=false`：`LearnImagePreprocessor` → `RedInkDetector` → `DeepSeekOcrClient` →
  `QuestionBlockGrouper`（按题号/行距聚合 OCR 文本块为题块）+ 红迹簇 → 候选题块：
  红迹相交=WRONG，其余=CORRECT（默认隐藏）；无 OCR 时退化为红迹簇候选。
- `useModel=true`：对每个候选题块用 `LearnImageCropper` 裁剪（含 1.5% 内边距、长边≤768）
  → `ModelGateway#describeImage` 逐块判定 `wrong/label/errorType/questionType/stem/confidence`；
  若没有候选题块则退回整页识别。
- 检索限定在当前任务教材与单元（`LearnRetrievalService#bestScoped`），低于阈值不关联。

### 2. 题目状态与展示（#68/#69/#70）
- `V10`：`learn_annotation.status`（`WRONG`/`CORRECT`/`UNSURE`，旧数据默认 `WRONG`）。
- 画布支持四角手柄（`nw/ne/sw/se`）缩放；编辑模式下未选中且无草稿时不渲染表单；
  选中正确题块可一键「标记为错题」。
- 筛选：全部 / 只看错误 / 只看正确 / 隐藏标记；默认「只看错误」（正确题块默认不显示）。

### 3. 章节自动关联与范围（#68b）
- 新接口 `GET /api/learn/tasks/{taskId}/chapters` 只返回任务绑定教材的章节；前端标注下拉改用它。
- 新增标注未指定章节且为错题时，按题干/标签在任务教材+单元内检索自动关联（阈值同召回）。

### 4. 其他（#71/#72/#73）
- 做题日期：`V10` 增加 `learn_upload_task.exam_date date not null default current_date`，
  创建/详情 DTO 增加 `examDate`，前端加日期选择（默认今天、不得晚于今天）。
- 总结格式：模板知识点定位增加「· 第 X–Y 页」分隔；`MarkdownView` 支持有序列表/引用/行内代码；
  模型提示词同步格式要求。总结按钮在任务 `ANALYZED/SUMMARIZED` 可用（轮询刷新后亮起）。
- 按钮白字白底：`.annotator-mode button` 之前覆盖了 `.learn-primary` 背景；改为只作用于缩放按钮与
  `.learn-secondary`，保留主按钮配色。

## 测试计划

- `./gradlew :learn:test :ai:test`：新增 `QuestionBlockGrouperTest`、`LearnImageCropperTest`；
  更新 `LearnSqlIT`（V10 列）、既有测试构造。
- `./gradlew build`、`npm run typecheck`、`npm run build`。
- 手工：开关默认关闭识别 → 出现红迹/OCR 候选框（正确隐藏）；打开开关 → 逐块判定；
  四角缩放、未选中隐藏表单、筛选原图、一键标错、章节下拉只含本教材、自动关联、日期、总结格式、编辑按钮文字。

## 替代方案

- 逐块调用仍用整页图：token 不会下降，拒绝。
- 把正确题块默认显示：干扰用户看错题，拒绝（以筛选切换）。
- 为做题日期新建表：单列即可，拒绝。
- 前端自行过滤全量教材章节：数据量大且仍可能跨学科，改为后端按任务教材返回。

## 后果

- 正面：默认识别不再消耗视觉模型 token；开关开启时逐块小图显著降本；正确题块可一键标错；
  章节下拉范围正确且支持自动关联；四角缩放与筛选改善操作。
- 负面：OCR 不可用时默认识别仅有红迹结果；逐块判定调用次数增加（每块一次小图请求）；
  OCR 分组启发式对无题号/密集排版可能不准（可手动补充/调整）。
- 未处理：题块检测模型（自训练）仍留待后续；`exam_date` 历史任务默认迁移为迁移执行日。

## 提交记录

- commit-id：`93076c5`（功能）；squash 合并 `7409c96c`（PR #89）
- 提交信息：`T68-73(learn): 红迹+OCR 管线、逐块判定开关、题目状态筛选、章节范围与日期`
- 生产：CI `test`（首次命中既有 `LearnTextbookJobServiceTest` flaky，重跑通过）与 CD 均成功；
  线上 `learn.kevivian.com` 资源 `learn-Cw-VZs0y.js` / `learn-CC4B-eXy.css`，首页 200、健康端点 200
