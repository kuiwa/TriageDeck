# ADR-0055 OCR purpose 切换为 rich_layout_recognition 并修复解析器

- 状态：已实施（仓库侧）
- 日期：2026-12-15
- 影响：`:learn`（`OcrMarkupParser`、`DeepSeekOcrClient`、`LearnProperties`）、`app/src/main/resources/application.yaml`、文档
- 依赖：ADR-0050（OCR 接入）、ADR-0054（OCR 管线诊断）

## 背景

实测 DeepSeek `/v1/tools/ocr`：
- `purpose=text_recognition` 只返回纯文本，无任何坐标标记，`OcrMarkupParser` 解析出的题块为空，
  识别只能退化为整页 LLM 或红迹框。
- `purpose=rich_layout_recognition` 返回 `<｜ref｜>类型<｜/ref｜><｜box｜>[[x1,y1,x2,y2]]<｜/box｜> 正文`，
  类型为 `text/title/list/table/image/header/page_number/aside_text` 等，正文在 `</box>` 之后；
  原解析器误把 ref 内的类型名当正文，导致正文丢失。
- 长图输出达到 8192 token 截断时会出现零面积重复占位块（如 `[[368,998,662,998]]`），需要过滤。

## 决策

1. 默认 `app.learn.ocr.purpose`、`LearnProperties.Ocr.purpose`、`DeepSeekOcrClient` 兜底值统一改为
   `rich_layout_recognition`（仍可用 `LEARN_OCR_PURPOSE` 覆盖）。
2. 重写 `OcrMarkupParser`：
   - 先归一化全角 `｜` 为 `|`，正则匹配完整标记；
   - 取每个标记 `</box>` 之后到下一个标记之前的文本作为正文；兼容旧格式（正文写在 ref 内且非已知类型）；
   - 跳过空正文以及 `image/list/page_number` 类型块；
   - 丢弃宽或高为 0 的退化框，并跳过连续完全相同的块（应对截断重复输出）；
   - 保留 `markerCount` 与 `droppedCount` 供诊断统计。
3. 硅基流动的 `deepseek-ai/DeepSeek-OCR` 只有 OpenAI 兼容 `chat/completions` 入口，返回格式不稳定且存在重复幻觉，不接入。

## 契约/代码改动清单

| 文件 | 改动 |
|---|---|
| `app/src/main/resources/application.yaml` | `app.learn.ocr.purpose` 默认 `rich_layout_recognition` |
| `learn/.../config/LearnProperties.java`、`service/DeepSeekOcrClient.java` | 默认 purpose 同步 |
| `learn/.../service/OcrMarkupParser.java` | 解析 rich_layout 格式、跳过无内容类型、退化/重复块过滤 |
| `learn/.../service/OcrMarkupParserTest.java` | 新增 rich_layout、退化/重复块测试 |
| `docs/02b-contract.md`、`docs/ops/learn-image-and-cost.md`、`docs/traceability.md` | 文档更新 |
| `.local/prompt.md` | #81 移入 DONE |

## 测试计划

- `OcrMarkupParserTest`：rich_layout 正文位置、跳过 `image/list/page_number`、零面积与连续重复块过滤、兼容旧格式。
- `./gradlew :learn:test`、`./gradlew build`。

## 替代方案

- 继续用 `text_recognition` 再靠 LLM 整页定位：无法利用 OCR 坐标，且成本与稳定性更差。
- 接入硅基流动 DeepSeek-OCR：接口不是 `/v1/tools/ocr`，需自拼 prompt，实测重复幻觉且坐标异常，放弃。

## 后果

- 正面：OCR 返回可用坐标题块，题块分组与标注可由 OCR 坐标驱动，LLM 只做逐块判定。
- 负面：`rich_layout_recognition` 输出 token 约为纯文本的两倍；超长图片仍可能被 8192 token 截断，
  依赖退化块过滤兜底，后续可考虑按页裁剪再调用。

## 提交记录

- commit-id：`140a821`（功能）；squash 合并 `f14e07db`（PR #95）
- 提交信息：`T81(learn): OCR purpose 改为 rich_layout_recognition 并修复解析器`
- 验证：`./gradlew :learn:test` 通过；CI 首次因既有 `LearnTextbookJobServiceTest` 偶发失败，重跑通过；CD 98 成功；线上健康端点与学习中心 200。
