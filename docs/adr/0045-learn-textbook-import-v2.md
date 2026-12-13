# ADR-0045 教材导入 v2：结构归一、知识点生成、JSON 主输入与页码

- 状态：已实施（仓库侧）
- 日期：2026-12-13
- 影响：`:learn`（解析链路与标注）、迁移 `V7__learn_import_v2.sql`、`docs/02b-contract.md`、
  `docs/api/openapi.yaml`、前端学习中心教材面板与标注面板、新增依赖 `commonmark`
- 依赖：ADR-0037（学习中心与教材 RAG）、ADR-0039（教材导入）、ADR-0041（后台解析任务）、
  ADR-0042（扫描版 OCR）

## 背景

任务 #46 提出：能否直接上传 MinerU 解析好的 Markdown 作为知识库，以便包含图片，并让
「错题定位、阶段总结」更好用。核查与实测后发现问题不在输入格式，而在解析链路：

1. **知识点恒为 0**：`TextbookTreeBuilder.build` 对每个章节固定返回 `List.of()` 知识点，
   docx/pdf 解析器从不生成知识点，只有手工 JSON 导入才有。任何 docx/pdf 导入都不可能产生知识点。
2. **层级不可信**：MinerU 导出的 docx（style `1`/`2`）混装作者名、课文名、活动名与目录行。
   用仓库现有解析器实跑人教版七年级上册 docx：209 个章节、**43 个顶级章节**，
   「目录」「朱自清」都成了顶级章节，「第一单元」被挂到「课外古诗词诵读」下。
3. **正文在库但不可见**：`LearnChapterView` 没有正文字段，教材详情只渲染章节名与知识点，
   用户感知为「内容被丢弃」；另有 20 个纯容器章节 content 为空。
4. **真实丢失点**：`TextbookTreeBuilder.build` 在存在标题时丢弃首个标题之前的正文
   （`loose` 仅在完全没有标题时才使用）。

同一 docx 上按语义规则做原型（剔除目录 9 块、前置页 8 块、作者行 33、伪标题 19 行降级）得到
**6 个单元 / 72 篇课文 / 69 个栏目**，正文保留 75,023 / 78,252 = 96%。

另外，MinerU 的多种输出（md / json / latex / docx / html）同源于同一份 middle json，
多喂几种不会带来新信息；其中 JSON 是唯一带块类型与页码的格式。

## 决策

### 1. JSON 为唯一入库输入，MD 只做校对

- `POST /api/learn/textbook-jobs` 主文件接受 MinerU 的 `content_list.json` /
  `structured_content.json`（兼容 V1 扁平数组与 V2 `pages[].blocks[]` 两种形状），
  也保留既有 `.docx` / `.pdf`。
- 可选 `reference` 参数接受 `.md`（≤8MB）：只用 commonmark 抽取标题序列，用于前端预览与
  「与 JSON 标题序列不一致」的 warning。**永远不参与建库，两份正文不合并。**
- 理由：JSON 带 `type`/`level`/`page_idx`/`table_body`；MD 是渲染结果，这些信息已被压平；
  两份同时参与建库会在召回里互相竞争，且需要脆弱的块级对齐。

### 2. 结构归一（跨格式共用）

新增 `TextbookStructureNormalizer`，把「样式层级」替换为「语义层级」：

1. 目录：标题为 `目 录` 起，剔除到下一个 单元/课文/栏目 标题；
2. 前置页：首个单元之前的块（封面、版权、书名页）剔除；
3. 伪标题降级为正文：`链接材料：`、`提示：`、`新教材最新配套同步资料/资源`、
   `本册封面及单元页图片说明`；
4. 单元（level 1）：`^第[一二三四五六七八九十]+单元`（允许「活动·探究」等后缀）；
5. 课文（level 2）：`^\d{1,2}\s*[\p{IsHan}《]` 或 `^《[^》]{1,20}》`；
6. 栏目（level 3）：`预习|阅读提示|思考·探究·积累|读读写写|写作|阅读综合实践|
   专题学习活动|名著导读|整本书阅读|任务[一二三]`；
7. 作者行（2–5 个汉字，可含 `·`）在 4–6 均未命中时丢弃；
8. 其它带样式的标题降级为 level 2，并计数提示「层级靠猜测」；
9. 文本清洗：全角/EM 空格归一、汉字间空格删除、标题去掉 MinerU 上标残留 `a`/`g`。

**规则顺序是契约**：单元必须早于作者名判断，否则「第二单元」「第三单元」会被当作作者行丢弃
（原型实测 6 个单元只剩 1 个，已写成测试用例）。

一条语义规则都没命中时（非语文类教材），整体回退到原始样式层级并给 warning，
不因规则不适配而破坏既有导入。

### 3. 知识点生成

新增 `KnowledgePointGenerator`：单元不生成（它是容器），课文与栏目各生成 1 个知识点
（`code = KP-<n>` / `KP-<n>-<m>`，`name` 用真实标题，`description` 取首段 120 字，每章 ≤20 个）。
这样 `learn_knowledge_point` 非空、切片有 `knowledge_point_id` 可挂、标注与总结的
「知识点定位」不再是空。

### 4. 正文可见与覆盖率自检

- `LearnChapterView` 增 `charCount`、`preview`（前 120 字）、`pageFrom`、`pageTo`；
- `LearnTextbookDraft` 增 `stats`（章节数、知识点数、正文字数、原始字数、各类丢弃计数）；
- 解析结束若 `charCount / sourceChars < 0.9` 追加 warning。

### 5. 页码

`V7` 给 `learn_textbook_chapter` 增 `page_from` / `page_to`（可空，非 PDF 输入或 docx 无页码时为空），
按章节子树内块的 `page_idx` 汇总；总结文案显示「第 X–Y 页」。导入请求的 `Chapter` 增两个可选字段。

### 6. 切片与召回

- 切片正文统一前缀 `章节：<path>`，按段落（空行）优先切分，默认 500 字（上限仍 2000）；
- 新增 `app.learn.recall-min-score`（默认 0.15），`LearnRetrievalService#best` 低于阈值返回空，
  不再「匹配不到也硬挂一个章节」。

### 7. 题干 stem

视觉提示词增加 `"stem"`（题干文字，可为空）；匹配 query 优先题干，空则回退 label。
`V7` 给 `learn_annotation` 增 `stem varchar(500) not null default ''`。

## 契约与代码改动清单

| 位置 | 改动 |
|---|---|
| `V7__learn_import_v2.sql` | 章节 `page_from/page_to` + 约束；标注 `stem`；任务表 `reference_name/reference_path` |
| `docs/02b-contract.md` | 限制表、表结构、章节视图、草稿 stats、任务 reference 接口、切片与阈值 |
| `docs/api/openapi.yaml` | `stem`、`pageFrom/pageTo`、`charCount/preview`、`stats`、`referenceName`、reference 端点 |
| `learn/.../service/TextbookStructureNormalizer.java` | 新增 |
| `learn/.../service/KnowledgePointGenerator.java` | 新增 |
| `learn/.../service/ContentListTextbookParser.java` | 新增 |
| `learn/.../service/MarkdownReferenceExtractor.java` | 新增 |
| `TextbookTreeBuilder` | `Block` 增 `page`；首个标题前的正文改为「前言」章节 |
| `LearnTextbookParseService` | 分派 `.json/.md`；统一过归一化与知识点生成；stats 与覆盖率 warning |
| `LearnTextbookJobService` | `.json` 主文件、`.md` reference；任务视图带 `referenceName` |
| `LearnUploadStore` | 参考文件独立目录与删除策略 |
| `LearnTextbookService` | 切片前缀、段落切分、页码落库 |
| `LearnRetrievalService` | 阈值 |
| `LearnAnalysisService` | stem 提示词与匹配优先 |
| `LearnSummaryService` | 页码文案 |
| 前端 `LearnApp.tsx` / `AnnotationCanvas.tsx` / `api.ts` | 参考文件、stats、预览、stem |

## 测试计划

- `TextbookStructureNormalizerTest`：目录/前置页/作者行/伪标题；单元/课文/栏目；
  **「第二单元」不被当作作者**；无规则命中回退。
- `KnowledgePointGeneratorTest`：课文/栏目各 1 个、code 稳定、≤20、摘要去换行。
- `ContentListTextbookParserTest`：V1/V2 两种形状、`doc_title` 降级、页码、表格降级。
- `MarkdownReferenceExtractorTest`：标题序列与不一致 warning。
- `TextbookTreeBuilderTest`：前言章节不丢正文。
- `LearnTextbookParseServiceTest` / `LearnTextbookJobServiceTest`：分派、reference、非法组合。
- `LearnTextbookServiceTest`：切片前缀、500 字、页码。
- `LearnRetrievalServiceTest`：阈值以下返回空。
- `LearnSqlIT`：`stem`、`page_from/page_to`、知识点落库。
- `LearnTextbookControllerTest`：reference 读取与 403。

回归验收（用真实人教版七年级上册 docx / 其 MinerU JSON）：

| 指标 | 目标 |
|---|---|
| 顶级章节 | 6 |
| 课文 / 栏目 | ≈72 / ≈69 |
| 知识点 | > 0 |
| 正文覆盖 | ≥ 96% |
| 噪声 | 「目录」「朱自清」「本册封面及单元页图片说明」不在章节树 |

## 替代方案

1. **只支持 MD**：结构信息被渲染压平，`# 朱自清` 与课文标题无法区分；且图片是第三方 CDN 外链，
   需自托管才有用，而教材详情页目前根本不展示图片。
2. **MD + JSON 都参与建库**：两份正文会在 pg_trgm 召回里重复竞争，且需块级模糊对齐与冲突裁决，
   复杂度远高于收益。改为「JSON 建库、MD 校对」。
3. **HTML / LaTeX 输入**：结构信息是 JSON 的子集，等于多维护两套解析器。
4. **Python 侧车跑 MinerU**：需要 torch/GPU 与独立容器，违反单进程与五容器拓扑；MinerU 已由用户离线执行。
5. **引 pgvector / 分词库**：本期先做题干 + 阈值 + 切片策略，算法效果不足时再评估。

## 后果

- 正面：上传即得到有知识点、有正文、层级正确的教材；错题定位不再硬挂章节；总结可给页码。
- 负面：语义规则是按人教版语文教材归纳的，其它学科/出版社可能命中不到规则而回退默认层级
  （有 warning 提示，人工仍可在草稿里修正）。
- 知识点由程序生成，名称准确（来自真实标题）但描述较粗；后续可让模型润色，不影响本期验收。

## 提交记录

- `46bdec2` T46(learn): 教材导入 v2——结构归一、知识点生成、JSON 主输入与页码

## 生产验证

- PR #74（CI 因 Maven Central 拉取超时失败一次，重跑后成功）；CD run 76 成功，
  线上镜像 tag `90a6af3b8ca8d4e5ce29b4a7c9daa6fcad5755d6`，app healthy。
- 线上实测（`learn.kevivian.com`，admin 经 guest 客户端 password grant 取 token；
  主文件 8.8MB `middle.json` + 260KB `.md`）：
  - `POST /api/learn/textbook-jobs` → `202`，`referenceName=verify.md`；
  - 3 秒内 `READY 100`，日志 `learn_textbook_job_ready chapters=6 chars=79873`；
  - 草稿 `stats`：`chapters=138 knowledgePoints=132 charCount=79873 sourceChars=86252
    droppedToc=9 droppedFront=8 droppedAuthors=31 demoted=55 demotedToBody=11`（覆盖率 92.6%）；
  - 6 个单元页码区间 7–29 / 30–51 / 52–83 / 84–111 / 112–137 / 138–166；
  - `GET /api/learn/textbook-jobs/{id}/reference` → `200`，260,824 字节；
  - warning 正常：忽略 72 个图片块、跳过目录 9 块与前置页 8 块、参考 MD 203 个标题与 JSON 138 个不一致；
  - 导入（临时 edition `v1-verify`）→ `200`，详情 138 章按树顺序返回（单元→课文→栏目），
    每章有 `pageFrom/pageTo`、`charCount`、`preview` 与知识点；验证后删除教材与任务均 `200`。
- 本地端到端同数据一致（6 单元 / 138 章 / 132 知识点 / 79,873 字）。
- 已知限制：`app.kevivian.com` 站点的 nginx 未设 `client_max_body_size`（默认 1m），
  经该域名上传教材会 `413`；教材管理请走 `learn.kevivian.com`（120m）。
- `:learn:test` 84 项（failures=0，5 项需 Docker 的 IT 跳过）；`./gradlew build`、
  `npm run typecheck`、`npm run build` 通过。
