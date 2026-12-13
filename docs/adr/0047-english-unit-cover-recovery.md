# ADR-0047 英语教材：按扉页恢复缺失单元，并给出补录提示

- 状态：已实施（仓库侧）
- 日期：2026-12-13
- 影响：`:learn`（英语结构归一）、`docs/02b-contract.md`、`docs/ops/learn-textbook-import.md`
- 依赖：ADR-0045（教材导入 v2）、ADR-0046（教材解析 v3）

## 背景

任务 #49 复核线上英语教材（人教版七年级上册，MinerU JSON）时发现：

1. **UNIT 2 与 UNIT 7 不存在**。这两页的单元序号是装饰性美术字，MinerU 只认出了单元名
   （`We're Family!`、`Happy Birthday!`），没有 `UNIT 2/7` 字样。旧规则只认 `^UNIT n`，
   于是这两个单元扉页降级成小节，被挂到 UNIT 1 / UNIT 6 下面；单元内的内容也因此归错父节点。
2. **缺口提示不可操作**。旧警告只说「未识别到 UNIT 2，请重新导出」，管理员既不知道去哪一页找，
   也不知道能否就地补。
3. **少量卡片标签被当成小节**：`Pauline Lee`（社交帖人名）、`Email Bill at`
   （被版面截断的句子，下半句在下一页）。

## 决策

### 1. 用扉页固定文字定位单元边界

人教版每个单元第一页都印着 `In this unit, you will …`。这行小字是正文/标题都无所谓，
按页扫描即可确定「哪些页是单元扉页」；扉页上**第一个像标题的标题块**就是单元名：

- 排除 `In this unit…`、`Look and share`、`BIG Question`、`Section A/B`、`Unit n`；
- 排除以 `?` 结尾的（那是单元大问题），长度 ≤60 字、≤8 词。

命中后该页标题一律提升为一级单元，**扉页上其余标题降为正文**（大问题、Look and share
等都是封面信息，不生成空章，正文不丢字）。

### 2. 缺失编号按前后顺序补

扉页标题自带 `UNIT n` 的用原文；没有的按顺序推：`We're Family!` 夹在 UNIT 1 与 UNIT 3
之间 → `UNIT 2 We're Family!`；`Happy Birthday!` 在 UNIT 6 之后 → `UNIT 7 Happy Birthday!`。
补出来的编号在草稿里明确写进 warnings（`已按扉页顺序补全单元编号：UNIT 2、UNIT 7`），
便于管理员核对，不做静默推断。

`matches()` 的判据同步放宽为「编号单元标题数 + 扉页数 ≥ 2」，否则一个单元编号全是图片的
英语教材仍然会整体回退到原始层级。

### 3. 缺口提示给页码窗口

扉页连文字都没有时（整页图片），代码不可能凭空知道单元名。此时的 warning 给出
「第 N 页之后、第 M 页之前没有标题」，并写明「请重新导出并保留标题，或在草稿里手工补一个
`UNIT k …` 章节后重新导入」——前端草稿文本框就在警告下方，手工补一章即可导入。

### 4. 两类噪声标题降为正文

| 形态 | 判据 | 例子 |
|---|---|---|
| 被版面截断的句子 | 以介词（at/in/on/to/for/with/from/about/of/by）结尾 | `Email Bill at` |
| 卡片/人名标签 | 2–3 个首字母大写的词，且同一页正文里**原样**出现该文本 | `Pauline Lee` |

人名标签要求「同页正文原样复现」，`Nature Club`、`Book Club` 这类真正的节标题
（正文里是小写或没有复现）不会误伤。

## 契约与代码改动清单

| 位置 | 改动 |
|---|---|
| `learn/.../service/EnglishTextbookNormalizer.java` | 扉页识别、编号推断、扉页降级、页码窗口提示、截断句与标签降级 |
| `learn/src/test/.../EnglishTextbookNormalizerTest.java` | 新增 4 个用例，保留既有用例 |
| `docs/02b-contract.md` | 教材结构归一 / 结构缺口两行 |
| `docs/ops/learn-textbook-import.md` | 英语单元缺失的核对与手工补录步骤 |
| `.local/prompt.md` | #49 移入 DONE，新增 #50 提交 AGENTS.md |

无 DDL、无接口字段变更（复用 `warnings` / `stats`）。

## 测试计划

- 扉页识别：`UNIT 1` + `We're Family!` + `UNIT 3` 三张扉页 → 一级章节依次为
  `UNIT 1 You and Me` / `UNIT 2 We're Family!` / `UNIT 3 My School`，`Look and share`
  与 `In this unit, you will` 进正文，warnings 含「已按扉页顺序补全单元编号」。
- 缺口提示：只有带页码的 UNIT 1 / UNIT 3 → warning 含「第 3 页之后、第 20 页之前」与「手工补」。
- 噪声：`Email Bill at` 进正文；`Pauline Lee`（同页正文复现）进正文；`Nature Club` 保留为小节。
- 真实文件预演（不提交）：`.local` 英语 10.4MB JSON 解析得到 7 个 UNIT、45 章、20 个根节点。
- `./gradlew :learn:test`、`./gradlew build`。

## 替代方案

1. **用目录页码重建单元**：目录块里单元名与页码粘在一起（`2 We're Family!What does family
   mean to you?p.27`），还要把印刷页码换算成 PDF 页码（本例偏差 9 页）。扉页规则不需要页码换算，
   也不依赖目录导出质量，优先采用。
2. **让管理员每次都手工补单元**：可以补，但每次重传都要补一遍，容易漏；能自动恢复的先自动恢复。
3. **按「小节数异常」推断单元边界**：不可靠，单元内小节数可能为 0（UNIT 2 全是练习题）。

## 后果

- 正面：英语教材的 7 个单元全部就位，单元内正文归属正确；缺口提示可直接照着补；
  `Pauline Lee`、`Email Bill at` 不再生成空章。
- 负面：扉页规则依赖 `In this unit, you will` 这行文字（人教/大部分初中英语教材都有）；
  其它版式退化为「编号单元」规则 + 页码窗口提示，不会更差。
- 扉页上的「大问题」不再是章节，改为正文，章节数略减（英语 54 → 45）。
- 重传教材会重建章节 ID（当前英语教材标注数为 0）。

## 提交记录

- PR #79：`2f842ec` T49(learn): 英语教材按扉页恢复缺失单元 → squash `01f63e3`
  （CI `test` 通过，CD 首次即成功，镜像 `01f63e3` 部署 healthy）

## 生产验证（2026-12-13）

部署镜像 `01f63e38f9e83c7337937172e9e4a6f46627354b`，app healthy。用 `.local` 的英语
MinerU JSON（10.4MB）+ MD（220KB）在 `learn.kevivian.com` 重建任务并导入（标注数为 0，整本替换）：

| 指标 | 修复前（ADR-0046） | 修复后 |
|---|---|---|
| UNIT 根节点 | 5（UNIT 2/7 缺失，内容挂错父节点） | **7**（UNIT 1–7 齐全） |
| 章节 / 根节点 | 54 / 18 | 45 / 20 |
| 知识点 / 切片 | 36 / 102 | 25 / 93 |
| 页码 | 53 章有 pageFrom/To | 20 个根节点均有页码（UNIT 1: 28–35 … UNIT 7: 76–90） |

- 草稿 warnings：`已按扉页顺序补全单元编号：UNIT 2、UNIT 7（原导出只有单元名，编号是图片）`；
  不再出现「未识别到 UNIT 2」。
- `Pauline Lee`、`Email Bill at` 不再是小节：根节点/二级章节里均无，正文仍可检索
  （`1a Look at the picture` 命中 3 条切片）。
- 校对参考：`GET /reference` 返回 219,620 字节（与本地文件一致），无「标题不一致」warning。
- 孤儿章节 0：45 章全部有切片；旧英语任务（54 章草稿）已删除，服务器临时文件已清理。
