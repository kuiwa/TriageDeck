# ADR-0082 学习中心试卷复原阶段 1：OCR 全量保留、图片裁剪与结构化文档

- 状态：已实施（待提交）
- 日期：2026-12-17
- 影响：`learn` 模块解析/分组/分析/任务服务、`V19`、诊断接口、任务 controller、前端学习中心
- 依据：`docs/plan/learn-exam-restore.md`、任务 #159

## 背景

任务 #159 反馈题集内容排版杂乱、OCR 表格按原始 HTML 打印；进一步梳理发现：
- `OcrMarkupParser` 丢弃 `image`、`page_number`，未知类型（如 `image_caption`）与空正文容器处理不完整；
- `QuestionBlockGrouper` 丢弃 `table/image/title/header/...`，并把 OCR 块按全局 `(y,x)` 拼接，双栏/同行多块会交错；
- OCR 图片块只有坐标没有图片内容，流程未裁剪保存，无法复原配图；
- 表格 HTML 进入 `questionText` 后前端以纯文本展示。

经与用户对齐，采用分阶段方案（先做阶段 1）：完整保留 OCR 全部内容，重新排版为结构化完整试卷，作为后续全题集/错题集/去手写的基础。

## 决策

1. **OCR 全量保留**：`OcrMarkupParser` 不再跳过任何已知类型（含 `image/page_number`），空正文容器保留为空文本块；新增 `image_caption` 已知类型；未知类型原样保留 `type`；仅过滤零面积、连续重复和无类型空块。`DiagnosticsBox` 与 `ocr_blocks_json` 增加 `type` 字段（兼容旧数据缺省按 text）。
2. **坐标阅读顺序**：新增 `OcrReadingOrder`：检测双栏（竖向空白带、两侧均有块且无跨栏块）先左栏后右栏；否则按行聚类（垂直重叠/中心接近）行内从左到右、行间从上到下。`QuestionBlockGrouper`、`LearnAnalysisService.joinBlocks`、`ExamStructureBuilder` 共用。
3. **分组修复**：题号正则兼容手写字母前缀 `(A) 1.`；`table` 块不再丢弃、按位置保留 HTML 并避免被间距误切；跨栏视为边界。
4. **图片资产**：新增 `V19` 表 `learn_exam_document`、`learn_exam_asset`；分析每页后对 `image` 块按归一化坐标从预处理原图裁剪 JPEG 存入任务目录 `assets/`，`image_caption` 靠近图片时记入 caption；提供鉴权读取接口；删除图片/任务级联清理，复制任务同步复制资产与文档。
5. **结构化文档**：新增 `ExamDocument` 与 `ExamStructureBuilder`，按页 → 页装饰/intro → 大题（标题、共享材料、题组答案/听力提示）→ 小题（题号、题干、选项、表格、配图）组织；无法归类块兜底进入大题共享区或 intro，保证不丢；分析完成后按页保存 JSON。旧任务无文档时从诊断 `ocr_blocks_json` 回建。
6. **前端渲染**：新增 `QuestionTextView`，按 `<table>...</table>` 切分并用 `DOMParser` 仅提取 `table/tr/td/th`、`colspan/rowspan`、`<br>` 渲染真实表格（不使用 `dangerouslySetInnerHTML`），解析失败回退文本；现有题集题干改用它。作业详情新增「完整试卷」面板展示页/大题/共享材料/小题，图片加载裁剪资产，支持打印完整试卷与避免拆题的打印样式。
7. **接口**：新增 `GET /api/learn/tasks/{taskId}/document`（#64）与 `GET /api/learn/tasks/{taskId}/assets/{assetId}`（#65）；诊断返回增加 `type`；同步契约、OpenAPI、前端 schema。

## 契约/代码改动清单

- 迁移：`app/src/main/resources/db/migration/V19__learn_exam_document.sql`
- 后端：`OcrMarkupParser`、`OcrReadingOrder`（新）、`QuestionBlockGrouper`、`ExamStructureBuilder`（新）、`ExamDocument`（新）、`LearnExamService`（新）、`LearnExamRepository`（新）、`LearnUploadStore`、`LearnAnalysisService`、`LearnTaskService`、`LearnTaskController`、`LearnImageDiagnosticsView`
- 前端：`api.ts`、`LearnApp.tsx`、`QuestionTextView.tsx`（新）、`ExamDocumentView.tsx`（新）、`learn.css`、`schema.d.ts`
- 文档：`docs/02b-contract.md`、`docs/api/openapi.yaml`、`docs/plan/learn-exam-restore.md`
- 测试：`OcrMarkupParserTest`（全保留/空图片/未知类型，按新行为更新）、`OcrReadingOrderTest`（新）、`ExamStructureBuilderTest`（新）、`QuestionBlockGrouperTest`（听力 `(A) 1.` 与表格保留）、`LearnSqlIT`（文档/资产读写与级联）

## 测试计划

- `./gradlew :learn:test`（含 SQL IT）
- `cd frontend && npm run build`
- 本地确认完整试卷面板、题集表格渲染与打印效果；确认后再提交推送。

## 替代方案

- 不改解析器、只在前端做表格渲染：仍会丢失图片、页眉页脚与表格块；不采用。
- 像素级还原原版式：OCR 块是文字行框，绝对定位易重叠且打印不可控；不采用，改为结构化重排版。
- 结构化文档实时由 OCR 块计算不落库：规则升级后旧任务展示漂移且难以扩展阶段 2/3；已确认允许 DDL，采用落库。

## 后果

- 正面：OCR 内容不丢；表格真实渲染；图片按坐标复原；双栏/听力/答案行切分更合理；为阶段 2/3/4 提供统一结构。
- 负面：新增两张表；分析时多一次图片裁剪与文档生成；旧任务需重新识别或回建（缺 type/图片块时降级）；旧解析测试需按新保留行为更新。

## 提交记录

- commit-id：`18b7845`
- 提交信息：`T159(learn): 试卷复原阶段 1（OCR 全保留/图片裁剪/结构化文档/表格渲染）`
