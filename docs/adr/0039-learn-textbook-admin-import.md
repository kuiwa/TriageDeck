# ADR-0039 学习中心教材：管理员导入界面、docx/pdf 解析与请求体加固

- 状态：已实施（仓库侧；待 CI 与生产验证回填）
- 日期：2026-12-11
- 影响：`:learn` 模块（解析/导出/能力端点/请求体过滤）；学习中心前端「教材知识库」；
  `learn` 构建依赖；契约 §1.6 与 §3 #52–#54；OpenAPI 与生成类型
- 依赖：ADR-0037（学习中心与教材 RAG）、ADR-0038（学习中心 SQL 修复与账号入口）

## 背景

任务 #40 的原始问题是「教材怎么上传、有什么要求」。核查结论：教材只能由 admin 调
`POST /api/learn/textbooks/import` 传 JSON，前端没有入口；同时暴露了四个问题：

1. 管理员每次都要手写/拼接 JSON，维护成本高，且无法「导出已有教材 → 修改 → 回传」；
2. 同一章节内知识点 `code` 重复会撞唯一索引，直接返回 500，排查困难；
3. 请求体 2MB 上限用 `getContentLengthLong()` 判断，`Transfer-Encoding: chunked` 时返回 -1，
   **上限可被完全绕过**；
4. 真实教材是 `.docx` / `.pdf`，逐字转成 JSON 不现实。

用户确认：教材由 **admin 统一维护**，普通用户（`learner`）只能上传自己任务的照片；
本次需要管理员导入界面、`.docx`/`.pdf` 解析，解析结果必须人工校对后才入库。

## 决策

### 1. 依赖：POI + PDFBox（本次唯一新增依赖）

| 坐标 | 用途 | 体积 |
|---|---|---|
| `org.apache.poi:poi-ooxml:5.5.1` | `.docx` 段落样式 → 章节树 | 含传递依赖约 10–12MB |
| `org.apache.pdfbox:pdfbox:3.0.8` | `.pdf` 文本 + 字号启发式 | 约 5MB |

- 两者均 Apache-2.0；版本固定在 `gradle/libs.versions.toml`，与 AGENTS §4 的「先批准再加」一致
  （用户已在本次任务中批准）。
- 不引入 `poi-scratchpad`（老 `.doc`），UI 提示另存为 `.docx`；不引入 Tika（体积更大，收益相同）。

### 2. 解析永不自动入库

- `POST /api/learn/textbooks/parse` 返回草稿（`textbook` + `chapters` + `warnings`），**不写数据库**。
- 管理员在前端校对 JSON 后再调 #34 导入；服务端仍做完整校验与幂等替换。
- `.docx`：`paragraph.getStyle()`（Heading1/2、中文 Word 的 `1`/`2`）→ `outlineLvl` →
  「第X单元 / 1.1」编号正则；表格按行并入正文。
- `.pdf`：以正文字号中位数为基准，`≥1.12×` 且形如章节编号、或 `≥1.3×` 且 ≤25 字的行视为标题。
  PDF 没有样式信息，结论必须人工复核；质量差的 PDF 建议先转 docx。
- 编号正则要求「数字之后是汉字或字母」，避免把 `3.5 × 4 = 14。` 这类算式误判成标题（测试覆盖）。
- 超长章节按 20000 字拆成「（续 N）」子章，保证回传时满足长度限制。

### 3. 导出与导入同构

- `GET /api/learn/textbooks/{id}/export` 返回与 #34 请求体完全相同的结构，
  行文由 `learn_textbook_chunk` 按 `ordinal` 拼回，直接支持「下载 → 改 → 回传」。
- 章节树由 `parentId` 重建（`TextbookTreeBuilder.nest`），与解析方向（`build`）共用同一份结构约定，
  两个方向都有单元测试。

### 4. 知识点 code 重复：后者覆盖

- 导入时按 `code` 归并（`LinkedHashMap`，保留首次出现的位置、取最后一次的值），
  不再撞 `uq_learn_knowledge_point_code`。
- 理由：导出回传、人工补录都会产生重复；把可预期的输入问题变成 500 只会掩盖真实故障。

### 5. 请求体上限改为按实际字节计数

- 新增 `LearnBodyLimitFilter`（仅 `/api/learn/textbooks/import`）：读取时计数，超限立即中断并返回
  400 `VALIDATION_FAILED`（契约既有语义，不新增错误码）；未超限则把读到的字节重新包给下游。
- 顺序放在 Spring Security（-100）之后，未认证请求仍先得到 401，不会因超大 body 抢先报 400。

### 6. 前端只做显隐，安全边界仍是 Casbin

- 新增 `GET /api/learn/capabilities` → `{"canCurate":bool}`。没有复用 `/api/whoami`，
  因为 learn 子域 nginx 只反代 `/api/learn/`，为它单开一条 location 需要人工改服务器配置。
- `canCurate=false` 时界面与之前完全一致（只读浏览）。

### 7. 契约变更

| 项 | 原值 | 新值 | 理由 |
|---|---|---|---|
| 章节 `content` | 2000 | 20000 | 真实教材一节常超 2000；切片仍按 2000 生成 |
| 导入请求体 | 2MB | 8MB | 整本教材 JSON 会超 2MB |
| multipart 单文件 | 8MB | 20MB | docx/pdf 常超 8MB；图片仍由服务层限 8MB |
| 知识点 `code` 重复 | 500 | 后者覆盖 | 见 §4 |

## 契约 / 代码改动清单

| 文件 | 改动 |
|---|---|
| `gradle/libs.versions.toml` | `poi = 5.5.1`、`pdfbox = 3.0.8` |
| `learn/build.gradle.kts` | 引入 `poi-ooxml`、`pdfbox` |
| `learn/.../service/DocxTextbookParser.java` | 新增：Word 章节树解析 |
| `learn/.../service/PdfTextbookParser.java` | 新增：PDF 字号启发式解析（含页数上限） |
| `learn/.../service/TextbookTreeBuilder.java` | 新增：块 → 树、扁平 → 树、按段切分 |
| `learn/.../service/LearnTextbookParseService.java` | 新增：扩展名/媒体类型分派与错误映射 |
| `learn/.../service/LearnParsedDocument.java` | 新增：解析结果载体 |
| `learn/.../api/LearnTextbookDraft.java`、`LearnCapabilitiesView.java` | 新增响应 DTO |
| `learn/.../api/LearnTextbookController.java` | 新增 #52 parse、#53 export、#54 capabilities |
| `learn/.../service/LearnTextbookService.java` | 导出、知识点去重 |
| `learn/.../repo/LearnTextbookRepository.java` | `chunkContents`：按章节拼回切片 |
| `learn/.../config/LearnBodyLimitFilter.java` | 新增：流式请求体上限 |
| `learn/.../config/LearnProperties.java` | `max-document-bytes`、`max-parse-pages`；导入上限默认 8MB |
| `app/src/main/resources/application.yaml` | multipart 单文件 20MB；`LEARN_MAX_DOCUMENT_BYTES`、`LEARN_MAX_PARSE_PAGES` |
| `frontend/src/learn/api.ts` | capabilities / parse / export / import / delete |
| `frontend/src/learn/LearnApp.tsx`、`learn.css` | 教材管理区（选文件→草稿→导入、导出、删除） |
| `docs/02b-contract.md` | §1.6 限制表；§3 #52–#54 |
| `docs/api/openapi.yaml`、`frontend/src/shared/api/schema.d.ts` | 新端点与 schema，类型重新生成 |
| `docs/ops/learn-textbook-import.md` | 新增：管理员操作手册 |
| `docs/traceability.md`、`docs/00-index.md`、`docs/ai-log/T40.md` | 同步 |

**无** DDL、Casbin 策略、nginx、compose 改动。

## 测试计划

1. `./gradlew :learn:test`
   - `DocxTextbookParserTest`：Heading 样式建树、无标题回退「全文」并告警、无样式时的编号识别；
   - `PdfTextbookParserTest`：大字号识别为标题、页数超限拒绝；
   - `TextbookTreeBuilderTest`：层级建树、超长拆分续章、扁平还原、空输入；
   - `LearnTextbookServiceTest`：同 `code` 后者覆盖；
   - `LearnBodyLimitFilterTest`：无 Content-Length 仍拦截、限内放行且 body 可读、其它路径不干预。
2. `./gradlew :learn:test :security:test` 全量。
3. `cd frontend && npm run typecheck && npm run build`。
4. 手工：admin 上传一份真实 `.docx` → 校对草稿 → 导入 → 导出回传（幂等）→ 删除。

## 替代方案

- **只做 JSON，不做界面**：管理员体验最差，且无法导出修改，拒绝。
- **服务端直接入库解析结果**：PDF 启发式误差大，会污染检索语料，拒绝。
- **引入 Tika 统一解析**：体积更大（数百 MB 传递依赖），且仍需自建章节结构，拒绝。
- **支持老 `.doc`**：需 `poi-scratchpad`，格式复杂且存量少，改为提示另存为 `.docx`。
- **复用 `/api/whoami` 判断 admin**：需在 learn 子域 nginx 增加 location，属于人工服务器操作，
  改为 `/api/learn/capabilities`。
- **提高 `content` 上限而不切分**：单条切片超过 2000 会破坏检索粒度，故「内容上限 20000、切片 2000」。

## 后果

- 正面：管理员可在界面上完成「文档 → 草稿 → 校对 → 导入 / 导出 / 删除」；
  教材可按需更新且幂等；重复知识点不再 500；请求体上限无法绕过。
- 负面：镜像增大约 15MB；PDF 解析质量依赖原文件结构，仍需人工校对；
  learn 子域多三个端点。
- 未处理：老 `.doc`；OCR（扫描版 PDF 无文本层时解析为空，会返回 400）；
  图片型教材的版面理解；教材版本对比/差异预览。

## 后续修订

- 2026-12-11：`POST /api/learn/textbooks/parse` 已由 **ADR-0041** 下线，改为异步任务
  `POST /api/learn/textbook-jobs`（大文件不再占用 HTTP 线程，进度与失败原因可查）；
  本节其余内容（解析策略、导出同构、去重、请求体字节计数）仍然有效。

## 提交记录

- commit-id：`d9caf5a`
- 提交信息：`learn(enhance): 管理员教材导入界面与 docx/pdf 解析，知识点覆盖与请求体上限加固 [ai-generated]`
