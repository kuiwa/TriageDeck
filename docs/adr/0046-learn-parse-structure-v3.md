# ADR-0046 教材解析 v3：英语 profile、作者上下文判定与校对参考集合比对

- 状态：已实施（仓库侧）
- 日期：2026-12-13
- 影响：`:learn`（结构归一、校对参考比对）、前端学习中心教材面板、
  `docs/02b-contract.md`、`docs/ops/learn-textbook-import.md`
- 依赖：ADR-0037（学习中心）、ADR-0041（后台解析任务）、ADR-0045（教材导入 v2）

## 背景

任务 #47–#49 核实了两本线上教材的解析结果，发现四类缺陷：

1. **诗题被当作者删掉**：`TextbookStructureNormalizer` 把 2–5 个汉字的标题一律当作者行。
   人教版七上的「观沧海」「次北固山下」「咏雪」都命中该规则，正文被并入上一课的「预习」栏。
2. **全角空格没有归一**：`normalizeSpaces` 先把 `\u2002/\u2003/\u3000` 换成哨兵字符，
   再做「单字被空格拆开」的合并；哨兵不是空格，`咏　雪` 永远合不成 `咏雪`。
3. **英语教材整体回退**：旧规则只认「第 N 单元」，英语是 `UNIT 1 You and Me`。
   `hasSemanticStructure` 失败后直接返回原始两级标题，线上得到 513 章 / 26 个顶级章节 /
   487 个知识点，`1a Look at…`、`Listen and circle…` 全是章节。
4. **校对参考没起到作用**：两个任务都没带 `.md`；即使带了，按位置逐项比对也会因为
   MD 保留了封面/目录/作者行而从第 1 个标题就报不一致。

## 决策

### 1. 按教材语言选择 profile

`TextbookStructureNormalizer.normalize` 入口不变，内部先判定：

- 至少 2 个 `^(Starter )?UNIT\s*\d` 标题 → **英语 profile**；
- 至少 2 个「第 N 单元」标题 → **中文 profile**；
- 都不满足 → 保持原层级 + warning（与 ADR-0045 一致）。

中文规则不再用于英语教材，反之亦然；两种 profile 都只在「识别到结构」时启用。

### 2. 中文 profile 的四处修正

1. **空白归一顺序**：全角/EM 空格先转半角，再合并「单字 + 空格 + 单字」，最后压缩连续空格。
2. **作者行上下文判定**：只有「上一个已输出标题是带编号课文」且「下一个标题是栏目
   （预习/思考·探究·积累/读读写写/…）」时才丢弃。`朱自清` 丢，`观沧海` 留。
3. **篇目细标题**：`…二首/两首/三首/四首/二则/三篇` 课文后面的无编号短标题降为三级。
   `4 古代诗歌四首` 下得到 4 首诗，`8《世说新语》二则` 下得到 2 则故事。
4. **附录与尾页**：`后记/附录/索引/致谢` 提升为根节点（且在篇目规则之前判断）；
   文末 10% 的学科名、`义务教育…教科书` 并入正文（不生成空章）；单独的 `阅读` 并入正文。

### 3. 新增英语 profile

`EnglishTextbookNormalizer` 只保留三类结构，其余标题降为正文：

| 结构 | 判定 | 层级 |
|---|---|---|
| 单元 | `^(Starter )?UNIT\s*\d` 且数字后有标题文字 | 1 |
| 附录 | `Listening Scripts / Pronunciation / Grammar / Vocabulary… / Reference Word List…`（原始一级） | 1，各自成根 |
| 小节 | 单元内的短标题（≤80 字、≤9 词、无句末标点） | 2 |

练习编号（`1a`）、祈使句练习（`Listen/Read/Circle/…`）、`Conversation n`、`Section A`、
`In this unit`、词表单词、页眉页脚 → 正文，**一个字都不丢**。标题修复：
`UNIT1You → UNIT 1 You`、`FavouriteSubject → Favourite Subject`、`UNITFun Clubs5 → UNIT 5 Fun Clubs`。
单元编号有缺口时给 warning（源文件的单元扉页常是图片，MinerU 不输出标题）。

### 4. 校对参考改为集合比对

- `LearnParsedDocument` 增 `rawTitles`（归一化前的标题序列）。
- `MarkdownReferenceExtractor.compare` 改为归一化多重集比对，报告只在 MD 出现 / 只在 JSON
  出现的标题（各最多 5 个）。
- 语义明确为「验证 MD 与 JSON 同源、JSON 遍历没漏块」；结构是否合理仍由 `stats`、
  warnings 与逐章预览判断。绝不拿 MD 修正草稿。

### 5. 前端可校对、可回看

- 「最近任务」的 READY 项可「查看草稿」（回填草稿/警告/统计/参考，不重新解析）。
- READY 且未上传参考时提示；参考预览标注「仅预览前 2 万字」并提供下载。
- 导入区说明 JSON/docx/pdf 是确定性规则解析，不调用大模型。

## 契约与代码改动清单

| 位置 | 改动 |
|---|---|
| `learn/.../service/TextbookStructureNormalizer.java` | 空白归一顺序、作者上下文、篇目细标题、附录、尾页、`阅读` |
| `learn/.../service/EnglishTextbookNormalizer.java` | 新增 |
| `learn/.../service/LearnParsedDocument.java` | 增 `rawTitles`（保留旧构造器） |
| `learn/.../service/LearnTextbookParseService.java` | profile 分派、收集 rawTitles |
| `learn/.../service/MarkdownReferenceExtractor.java` | 多重集比对 |
| `learn/.../service/LearnTextbookJobService.java` | 传 rawTitles 比对 |
| `frontend/src/learn/LearnApp.tsx` | 历史草稿、参考下载、提示文案 |
| `docs/02b-contract.md` | 校对参考语义、解析规则说明 |
| `docs/ops/learn-textbook-import.md` | 校对步骤、英语限制、重传流程 |

无 DDL、无接口字段变更（`stats` / `warnings` 复用）。

## 测试计划

- `TextbookStructureNormalizerTest`：全角空格合并；作者上下文（作者丢、诗题留）；
  `…四首/二则` 下的篇目为三级；`后记` 为根；文末封面不生成章节。
- `EnglishTextbookNormalizerTest`：粘连标题修复；UNIT/附录成根；练习句、词表、
  `Conversation`、`Section A` 降为正文且文本保留；单元缺口 warning。
- `MarkdownReferenceExtractorTest`：多重集差异（MD 多、JSON 多、重复计数）、空格/HTML 归一、空参考。
- 真实文件预演（不提交）：`.local` 语文 9.2MB JSON + 260KB MD、英语 10.4MB JSON + 220KB MD。

## 替代方案

1. **只修中文，英语留待后续**：英语 513 章的章节定位会继续误导阶段总结与错题定位，不能接受。
2. **英语用 MD 重建**：MD 与 JSON 同源，同样缺少单元扉页标题，问题不会变好。
3. **用目录页码重建英语单元**：目录块本身是文本、页码需要与页序对齐，规则复杂且对导出质量敏感；
   本期先做确定性结构识别，缺口用 warning 暴露。
4. **保留按位置比对、只过滤噪声**：位置对齐仍依赖两边标题一一对应，一旦规则升级就失效。

## 后果

- 正面：语文诗题/故事归位、`咏雪` 归一、`后记` 独立；英语从 513 章降到约 55 章，
  487 个练习句不再成为章节但正文仍可检索；历史草稿可回看。
- 负面：英语源文件缺少 UNIT 2/7 的标题块，代码无法补回，只能提示重新导出或手工补；
  中文「无法判定层级」的标题会以二级章节保留（比丢弃更安全），章节数比旧版多约 25 个。
- 重传教材会重建章节 ID；上线前两本书的标注数为 0，替换无影响。

## 提交记录

- PR #76：`4fb5308` T47(learn): 修复教材结构归一与校对参考 → squash `eec56ea`
- PR #77：`54478aa` T47(learn): 修正上标残留与词典合并行 → squash `bd32bef`
  （首次 CD 因 Maven Central 429 失败，重跑成功）

## 生产验证（2026-12-13）

部署镜像 `bd32bef2bbfe27f1c6e8c3b39b5477d11adc6f31`，app healthy。用 `.local` 两本
MinerU JSON + MD 在 `learn.kevivian.com` 重新建任务并导入：

| 指标 | 语文/七年级 | 英语/七年级 |
|---|---|---|
| 章节 / 根节点 | 163 / 7（6 单元 + 后记） | 54 / 18（前言 + 7 个 Starter 小节 + 5 个 UNIT + 5 个附录） |
| 知识点 | 156 | 36 |
| 切片 / 正文 | 170 / 83,791 字（源 86,252，≈97%） | 102 / 135,438 字（含前缀；源 132,377） |
| 页码 | 163 章全部有 pageFrom/To | 53 章有页码 |

- 语文：`观沧海`、`次北固山下`、`闻王昌龄左迁龙标遥有此寄` 是 `4 古代诗歌四首` 的三级章节；
  `咏雪`、`陈太丘与友期行` 挂在 `8 《世说新语》二则` 下；`咏雪` 长度 2（无空格）；`后记` 为根。
- 英语：`1a`/`2c` 等练习标题 0 个；`1a Look at the picture` 仍可在切片中检索（6 条）；
  单元缺口 warning 为「未识别到 UNIT 2」；词典合并行 `A asleep sleeping` 已并入正文。
- 校对参考：两个任务均带 `.md`，`GET /reference` 分别返回 260,824 / 219,620 字节，
  与本地文件一致；草稿 warnings 中没有「标题不一致」，说明 JSON 原始标题与 MD 集合完全一致。
- 前端：线上 bundle 含「查看草稿」「仅预览前 2 万字」「确定性规则」文案。
- 已知限制：英语 UNIT 2（以及未出现在主文中的 UNIT 7）在源 JSON 里没有标题块，
  需要重新导出或手工补；重传会重建章节 ID（本次两本书标注数为 0，无影响）。
  **后续修复**：ADR-0047 改为按单元扉页的 `In this unit, you will` 定位边界并补全编号，
  生产已恢复为 7 个 UNIT（45 章 / 20 根 / 93 切片）。
