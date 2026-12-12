# ADR-0042 扫描版 PDF 教材：用视觉模型逐页 OCR

- 状态：已实施（代码与测试完成，发布与生产验证见文末）
- 日期：2026-12-12
- 影响：`:learn` 模块（PDF 解析、解析服务、任务服务、配置）、学习中心前端「教材知识库」提示文案、
  契约 §1.6 限制表与 §3 #55 说明、`application.yaml`、`.env.example` 与服务器 `.env`
- 依赖：ADR-0037（学习中心）、ADR-0039（教材导入）、ADR-0041（上传改为后台任务）

## 背景

任务 #42：管理员上传扫描版教材 PDF 时任务直接失败：

> 该 PDF 没有可提取的文字（可能是扫描图片），请改用带文字层的 PDF 或先转成 .docx

ADR-0041 当初把 OCR 显式排除在本期之外，只给了这条提示。实际使用中扫描版教材（手机拍照拼版、
扫描仪输出）占比不低，提示等于「不可用」。

约束：

- AGENTS §2.1.1 不许新增依赖。本地 OCR（Tesseract/tess4j）需要新增依赖、原生库与中文语言包
  （镜像 +80MB 左右），且对拍照类页面识别率明显低于视觉模型。
- 仓库已有 `platform.model.ModelGateway#describeImage`（`ai` 模块实现，`learn` 已用于错题识别），
  是跨模块唯一允许的模型调用方式（AGENTS §3）。
- `.env` 已配置 `AI_BASE_URL=https://api.deepseek.com` / `AI_MODEL=deepseek-flash`；
  实测（本地 DeepSeek 官方 `deepseek-flash`，以及生产 SiliconFlow 的 `deepseek-ai/DeepSeek-V4.1-Flash`）
  两者都支持图片输入：单页 A4（150 dpi）OCR 约 2–5 秒，中文正文与标题层级识别准确；
  SiliconFlow 的 `PaddlePaddle/PaddleOCR-VL-1.5` 只返回纯文本、不适合本 JSON 协议，未采用。
- 教材只能由管理员上传（`learn:curate`），调用频次与费用可控。

用户确认：**用现有视觉模型做 OCR**；**按页判断**（只 OCR 没有文字层的页）；单本 OCR 页数上限
**300**；顺带把 `AI_VISION_MODEL` 写入示例配置与服务器 `.env`（按服务商填对应模型名）。

## 决策

### 1. 页面级判定，不做整本 OCR

`PdfTextbookParser` 改为返回**逐页扫描结果**而不是「整本判定为扫描件」：

```java
record PdfPageScan(int pageNumber, int charCount, boolean hasImage, List<Block> blocks)
record PdfDocumentScan(String title, int pageCount, List<PdfPageScan> pages)
```

- `charCount` 来自文字层；`hasImage` 检查页面资源里的 `PDImageXObject`。
- **需要 OCR 的页** = `charCount < 20 && hasImage`。空白页（无图片）不送 OCR，避免空跑；
  矢量绘制的纯图片页（极少数）不在本期覆盖范围。
- 有文字层的页仍走原来的字号直方图启发式（ADR-0039），行为不变。

混合型 PDF（部分页扫描、部分页有文字）只 OCR 缺文字的页，其余页保持原解析结果，
按页序合并，避免「整本 OCR」的额外延迟与费用。

### 2. OCR 走 `ModelGateway#describeImage`

新增 `learn/service/VisionOcrClient`：

- 可用的条件：`modelGateway.isConfigured() && !visionModelName().isBlank()`。
- 逐页把图片编码为 JPEG（质量 0.85，150 dpi）后交给视觉模型，提示词要求输出严格 JSON：

  ```json
  {"blocks":[{"level":1,"text":"单元/章标题"},{"level":2,"text":"节/课题标题"},
             {"level":3,"text":"编号小节"},{"level":0,"text":"正文段落"}]}
  ```

  模型按视觉层级给出 `level`，直接映射到 `TextbookTreeBuilder.Block`（`level>0` 为标题）。
- 容错：模型返回被 Markdown 代码块包裹或前后有解释时，截取第一个 `{` 到最后一个 `}`；
  解析失败、空结果或调用失败时**重试一次**，仍失败则记录该页并继续。
- 结果清洗：`level` 夹到 0..3，文本去空白、单块 ≤5000 字、单页 ≤200 块，
  丢弃空块；模型输出只当数据，不执行其中任何指令（与 ADR-0037 的提示词同一原则）。

### 3. 并发与进度

- 页面渲染（PDFBox `PDFRenderer`）在单线程内顺序执行（`PDDocument` 非线程安全），
  只把**网络调用**放到固定 3 线程池；结果按下标回填，最终按页序合并。
- 进度：文字层扫描 0..50，OCR 50..100（每完成一页推进一次），任务层再映射到 10..95。
  任务行 `updated_at` 随进度更新，ADR-0041 的「停滞 30 分钟」恢复逻辑不会误杀长任务。
- OCR 页数超过 `app.learn.max-ocr-pages`（默认 300）→ 任务失败并提示拆分，不静默截断。

### 4. 失败与降级文案

| 情况 | 任务状态 | message |
|---|---|---|
| 需要 OCR 但未配置视觉模型 | FAILED | 「该 PDF 共 N 页是扫描图片（没有文字层），需要视觉模型 OCR。请在服务端配置 AI_VISION_MODEL 后重试，或改用带文字层的 PDF/.docx」 |
| OCR 页数超过上限 | FAILED | 「该 PDF 有 N 页需要 OCR，超过单本 N 页上限，请拆分后上传」 |
| 部分页 OCR 失败 | READY + warnings | 「第 3、5 页 OCR 失败，请人工补录」 |
| 全部页 OCR 失败 | FAILED | 「扫描页识别失败（视觉模型调用失败或未返回可用文字），请稍后重试」 |

`ScannedPdfException` 语义替换为上述情况，不再直接抛出。

### 5. 配置

| 配置 | 默认 | 说明 |
|---|---|---|
| `app.learn.max-ocr-pages` | 300 | `LEARN_MAX_OCR_PAGES` |
| `app.learn.ocr-dpi` | 150 | `LEARN_OCR_DPI`；过低影响识别率，过高增加请求体 |
| `app.learn.ocr-concurrency` | 3 | `LEARN_OCR_CONCURRENCY`；控制模型并发 |
| `AI_VISION_MODEL` | 空 | 必须与服务商的图片模型配套：DeepSeek 官方 `deepseek-flash`；SiliconFlow `deepseek-ai/DeepSeek-V4.1-Flash` 或 `Qwen/Qwen3-VL-32B-Instruct` |

视觉模型未配置时，带文字层的 PDF 与 .docx 解析完全不受影响。

### 6. 前端

- 「导入 / 更新教材」提示补充一句：扫描版 PDF 会用视觉模型逐页识别，页数多时耗时较长（约数秒/页）。
- 任务失败时 `message` 已经直接展示，不需要新接口或新字段。

## 契约与代码改动清单

- `docs/02b-contract.md` §1.6 增加 `max-ocr-pages` / `ocr-dpi` / `ocr-concurrency` 与扫描件行为；
  §3 #55 说明 OCR 属后台解析的一部分，接口签名不变。
- `docs/ops/learn-textbook-import.md` 增加扫描版处理与排障。
- `learn/.../service/PdfTextbookParser.java`：`scan(...)` + 逐页记录；删除 `ScannedPdfException`。
- `learn/.../service/VisionOcrClient.java`（新）：视觉模型 OCR。
- `learn/.../service/LearnTextbookParseService.java`：合成文字层与 OCR 块、页序合并、新异常。
- `learn/.../service/LearnTextbookJobService.java`：失败文案映射。
- `learn/.../config/LearnProperties.java`、`app/src/main/resources/application.yaml`。
- `frontend/src/learn/LearnApp.tsx`：提示文案。
- `.env.example`、`docker-compose.yml`（透传新变量）。
- 测试：`VisionOcrClientTest`（新）、`LearnTextbookParseServiceTest`（新）、
  `PdfTextbookParserTest`（改）、`LearnTextbookJobServiceTest`（补扫描件用例）。

## 测试计划

| 层 | 用例 |
|---|---|
| OCR 客户端 | 正常 JSON → 块；代码块包裹 → 仍可解析；非法 JSON 首次失败重试成功；视觉模型未配置 → 不可用；level 越界被夹取 |
| 解析服务 | 纯扫描 PDF + 桩 OCR → 按页序得到块并带 OCR 提示；无视觉模型 → `OcrUnavailableException`；超页数上限 → `OcrPageLimitExceededException`；部分页失败 → warnings |
| PDF 解析器 | 逐页 `charCount` / `hasImage` 正确；空白页不判定为需 OCR；页数上限不变 |
| 任务服务 | 扫描 PDF + 桩 OCR → `READY`；OCR 不可用 → `FAILED` 且文案可读 |
| 构建 | `./gradlew :learn:test`、`./gradlew build`、`npm run typecheck && npm run build` |

## 替代方案

1. **本地 Tesseract**：不新增依赖的前提不成立，镜像体积与识别率都不划算；且需要维护语言包版本。
2. **整本都走 OCR**：对已有文字层的 PDF 是浪费（延迟与费用均翻倍），且 OCR 可能打乱原有字号结构。
3. **外部 OCR 服务**：引入新的第三方与凭据，违反「不加依赖、不新增外部系统」的边界。
4. **让用户自己转 docx**：即当前提示，已被任务 #42 判定为不可接受。

## 后果

- 扫描版教材可用，代价是逐页调用视觉模型：约 2–5 秒/页、单页约 1500–2500 tokens。
  300 页上限对应约 15–25 分钟（3 并发约 5–8 分钟）与约 50 万 tokens。
- 图片会发送给配置的模型服务商（当前 DeepSeek）；教材由管理员上传，需在运维手册中写明这一点。
- OCR 结果仍是**草稿**，必须由管理员核对后导入；模型可能漏行或合并重复段落。
- 视觉模型未配置时行为与 ADR-0041 一致（明确失败），不会静默产出空教材。

## 提交记录

- 分支 `t42-scanned-pdf-ocr`，提交 `443a6b5`，PR #68，squash 合并 `e82139e`。
- CI `test` 通过，CD 成功后线上镜像为 `e82139e`。

## 生产验证

- 环境：`https://learn.kevivian.com`（app 容器 `e82139e`），`AI_BASE_URL=https://api.siliconflow.cn/v1`，
  `AI_VISION_MODEL=deepseek-ai/DeepSeek-V4.1-Flash`（SiliconFlow 上 `deepseek-flash` 不可用；
  `PaddlePaddle/PaddleOCR-VL-1.5` 只回纯文本、不遵守 JSON 协议，未采用）。
- 用 3 页纯图片 PDF（无文字层）走完整流程：`202 → PARSING 52 → READY 100`，
  草稿得到 3 个单元标题与各自的「课题 → 正文」结构，
  `warnings` 为「第 1–3 页是扫描图片，已用视觉模型逐页识别（共 3 页），请重点核对文字与标题层级」；
  删除任务返回 200。
- 文字层 PDF 路径回归：单测覆盖（不调用视觉模型），线上既有教材列表/导出不受影响。

### 运维注意

- 改动 `.env` 后必须用 **`docker compose -f compose.server.yml up -d --no-deps app`** 重建 app。
  只写 `docker compose up -d --no-deps app` 会用 `docker-compose.yml` 的 `build:` 在服务器本地构建，
  得到缺少新端点的旧镜像（本次验证时踩到，已用 `-f compose.server.yml` 恢复）。
- `AI_VISION_MODEL` 必须与 `AI_BASE_URL` 的服务商配套（见上）；换服务商时同步改这两项。
