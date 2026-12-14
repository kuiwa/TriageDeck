# ADR-0049 错题识别准确率：重新识别幂等、批改痕迹约束、置信度与框修正

- 状态：已实施（仓库侧）
- 日期：2026-12-14
- 影响：`:learn`（分析提示词、标注解析、图片预处理、标注仓库）、前端学习中心标注画布、
  `app/src/main/resources/application.yaml`
- 依赖：ADR-0037（学习中心与视觉识别）、ADR-0042（`AI_VISION_MODEL` 选型）、
  ADR-0045（`stem` 参与章节召回）

## 背景

任务 #51 反馈线上错题识别有三类问题：不是错题也被框、错了却没框、框选对了但位置偏。
核对代码后确认当前链路是：

> 整页照片 → 视觉模型一次调用 → 直接输出「框 + 描述 + 错因 + 题干」

它既没有独立的红笔/批改痕迹检测，也没有“读答案再判对错”的第二阶段；提示词虽然要求找
“红叉、扣分、圈出”，但同时要求模型给描述和错因，模型会混入自己的解题判断。除此之外还有三个
确定缺陷：

1. **重新识别会叠加旧框**：`startAnalysis` 允许 `ANALYZED → ANALYZING`，分析只 `insert`
   `source=MODEL` 的标注，从不清理上一轮，点几次就叠几套框。
2. **置信度没有来源**：提示词没有要求模型输出 `confidence`，解析时缺省 0.5，因此既不能过滤
   低置信度，也不能在界面上提示“待确认”；同时没有小框过滤、重叠去重。
3. **模型看到的图与用户看到的图可能不是同一方向**：上传原图直接以 data URL 发送，
   不做 EXIF 方向归一、不限制长边；浏览器会按 EXIF 旋转显示，模型端是否旋转取决于服务商。
   整页大图还会被服务商下采样，红叉/扣分这类小目标容易丢失，框也随之变粗。

## 决策

### 1. 重新识别按“整批替换”处理

- 分析先把所有图片的模型结果收集到内存（≤9 图 × 30 框），模型调用期间不持有事务。
- 收集完成后在一个事务里 `delete from learn_annotation where task_id=? and source='MODEL'`
  再批量插入新结果；`source=MANUAL` 的手工标注永远保留。
- 所有图片都没有拿到模型回复（网络/解析全失败）时**不替换**旧标注，任务仍置 `ANALYZED`，
  `errorMessage` 写明“视觉模型未返回结果”，避免一次失败把已有结果清空。
- 只处理 `source=MODEL`，不做 DDL 变更；`learn_annotation` 结构与唯一约束不变。

### 2. 提示词只认“老师批改痕迹”

- 明确“只标注老师明确判错的位置（红叉、半勾、扣分、圈出、批注）”；没有批改痕迹的题，
  即使模型认为答案错也不标。
- 明确框的语义：“框住整道题（题干 + 作答区域），不要只框红叉/分数；同一道题只输出一个框”。
- 要求 `confidence`（0..1），`errorType` 无依据时写“其他”，`stem` 仍优先抄题干原文。
- 坐标仍用归一化 0..1，避免改动既有解析与契约；要求保留 4 位小数、紧贴题目边界。

### 3. 解析层增加质量门槛

新增 `ModelAnnotationParser`（包内类），统一做：

| 规则 | 取值 | 说明 |
|---|---|---|
| 坐标合法性 | 0..1 且 `x+w`、`y+h` ≤ 1.00001 | 非法项丢弃，不整批失败 |
| 最小框 | 宽或高 < 0.01 | 过滤红叉/噪点级小框 |
| 置信度 | 缺失或 ≤0 时取 0.6；< 0.55 丢弃 | 模型明确给低分的不入库 |
| 重叠 | IoU ≥ 0.6，或较小框 80% 被包含 | 保留置信度高者，避免同题多框 |
| 单页上限 | 30 | 防止异常输出刷库 |
| 排序 | 先 `y` 后 `x` | 前端列表按卷面顺序 |

`stripCodeFence` 与 `normalizeErrorType` 同时抽到 `ModelJsonReply` / `AnnotationErrorTypes`，
供分析、总结、阶段汇总共用（此前三处各写一份）。

### 4. 模型输入统一做方向归一与缩放

新增 `LearnImagePreprocessor`：

- 仅处理 JPEG/PNG；WebP 或无法解码的字节原样透传（JDK ImageIO 不保证支持 WebP）。
- 解析 JPEG EXIF Orientation（1..8），转正后再缩放；长边超过
  `app.learn.model-image-max-edge`（默认 2048）时按比例缩小。
- 方向为 1 且长边不超限时**不重新编码**，避免无谓损失。
- 只影响发给模型的字节，**不覆盖用户上传的原图**；展示仍走原图，浏览器负责 EXIF 旋转，
  两者方向一致。已有历史图片在下一次分析时同样生效，无需迁移。

### 5. 前端允许直接修正框，并提示低置信度

- 选中已有框后可拖动移动、拖右下角手柄缩放；松手即保存几何（`PATCH` 只改框，不动文本），
  失败则回滚提示。此前只能删除重画。
- 模型框 `confidence < 0.75` 显示黄色“待确认”样式，列表展示百分比；手工标注仍为 100%。
- `保存修改` 保留原有知识点归属；只有用户改了章节才清空知识点，避免后端 400。

## 契约 / 代码改动清单

| 文件 | 改动 |
|---|---|
| `learn/.../service/LearnAnalysisService.java` | 提示词收紧；按图收集结果；事务内整批替换模型标注；失败不清空旧结果 |
| `learn/.../service/ModelAnnotationParser.java`（新） | 解析、校验、置信度过滤、小框过滤、重叠去重、排序 |
| `learn/.../service/LearnImagePreprocessor.java`（新） | EXIF 方向归一、长边缩放、不可解码透传 |
| `learn/.../service/ModelJsonReply.java`、`AnnotationErrorTypes.java`（新） | 抽取三处重复的代码块剥离与错因归一 |
| `learn/.../service/LearnSummaryService.java`、`LearnStageReportService.java` | 改用共享的 `stripCodeFence` |
| `learn/.../repo/LearnTaskRepository.java` | 新增 `deleteModelAnnotations(taskId)` |
| `learn/.../config/LearnProperties.java`、`app/.../application.yaml` | 新增 `app.learn.model-image-max-edge`（`LEARN_MODEL_IMAGE_MAX_EDGE`，默认 2048） |
| `learn/src/test/.../ModelAnnotationParserTest.java`、`LearnImagePreprocessorTest.java`（新） | 解析规则与预处理回归 |
| `frontend/src/learn/components/AnnotationCanvas.tsx`、`learn.css` | 拖动/缩放框、低置信度提示、保留归属 |

无 DDL、无接口契约变更，`docs/02b-contract.md` 与 `docs/api/openapi.yaml` 不需要改。

## 测试计划

1. `./gradlew :learn:test`
   - 解析：合法项、低置信度丢弃、缺失置信度保留、小框丢弃、重叠去重、代码块包裹、
     错因归一、越界丢弃、按卷面顺序排序。
   - 预处理：长边缩放、EXIF Orientation=6 旋正后宽高互换、不可解码字节透传。
   - 既有总结/阶段汇总/教材解析测试全部通过（共享 `stripCodeFence` 行为不变）。
2. `./gradlew build`；`cd frontend && npm run typecheck && npm run build`。
3. 手工：上传含红叉的试卷 → 识别 → 删除误报、拖动/缩放框 → 再次“重新识别”，
   确认旧模型框被替换、手工框保留；低置信度框显示黄色。

## 替代方案

- **引入专用版面/OCR 模型（PaddleOCR-PP-Structure 等）做两阶段识别**：效果更好，但要新增依赖、
  增大镜像并调整部署；本期先用“提示词 + 预处理 + 过滤 + 人工修正”把可控部分做扎实（P1 候选）。
- **用红笔像素掩码做本地检测**：无需新依赖，但对铅笔、蓝笔、半勾批改覆盖不足，误检也不低；
  先不引入，留作与模型结果交叉验证的后续方案。
- **重新分析时保留旧模型框、只追加新框**：会继续叠加重复框，拒绝。
- **把方向归一后的图覆盖原图**：会降低用户查看原图的分辨率，且历史图片需要迁移，拒绝。

## 后果

- 正面：重新识别行为可预期；误报和重复框减少；小目标/方向问题得到缓解；用户可直接修正框，
  不再“删了重画”；低置信度可见，便于人工复核。
- 负面：低置信度阈值是经验值（0.55/0.75），需要真实样本继续校准；每张图多一次解码开销
  （仅在需要旋转或缩放时）；预处理不覆盖原图，历史图片的展示仍依赖浏览器 EXIF 处理。
  若视觉服务商自己也按 EXIF 转正，可能出现重复旋转（坐标方向不一致），需要线上样本核对；
  届时可改为“只缩放、不转正”或统一以服务商行为为准。
- 未处理：题号切分与逐题裁剪、红笔检测、多模型投票、专用评测集；这些是下一步提升召回率的主路径。

## 提交记录

- commit-id：`b78f927`（功能）、`6a1f989`（ADR 回填）；squash 合并 `2baf8e4`（PR #83）
- 提交信息：`T51(learn): 错题识别幂等、批改痕迹约束与框修正`
- 生产：CI `test` 成功，CD 成功；线上 `learn-*.css/js` 哈希与本地构建一致（含 `box-handle`），
  `/api/learn/**` 匿名 401，`app.kevivian.com/actuator/health` 200
