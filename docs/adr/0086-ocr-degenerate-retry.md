# ADR-0086 OCR 退化输出检测、自动重试与全局重试次数设置

- 状态：已实施（待提交）
- 日期：2026-12-18
- 影响：`learn` 模块 OCR 解析/客户端/分析服务、全局设置（V20）、Casbin `learn:configure`、学习中心前端设置页
- 依据：任务 159 后续排查（`67ee1547` 与 `e4635e17` 对比）

## 背景

用户反馈「完整试卷」只有第 12 题完整，13–17 题缺少 B/C 选项；对比发现阶段 1 任务
`67ee1547-b0a5-48c7-95d8-b85cccb60b18` 正常，阶段 2 任务 `e4635e17-7a92-432b-a8ae-310b80dfe5e7` 缺项。

排查结论（服务器 DB/日志核对）：
- 两任务 3 张图片 md5 完全一致；`e4635e17` 是 `2305a9c2` 的副本任务，2026-12-17 23:11 UTC 复制后重新识别。
- 阶段 2 对切题只改了 1 行（`ExamStructureBuilder` 末尾套 `ExamDocumentIds.assignIds` 补稳定 ID），
  `document_json` 与 `ocr_blocks_json` 逐块一致，无过滤/丢弃选项逻辑。
- 真正差异在 OCR 返回：日志
  `action=learn_ocr_response pages=1 rawLength=27571 markers=417 blocks=45 dropped=372`
  （正常页 53–71 markers、丢弃 0–6）；DB `ocr_raw_text` 从 Q11/12 起逐渐漏 B/C 选项，
  末尾对 `A. Her age.` 连续输出 256 个相同坐标零高度块 `[[87,947,589,947]]`（丢弃率 89.2%）。
- 对照：阶段 2 镜像下 `94456288`（60 blocks）与阶段 1 的 `2305a9c2`（71 blocks）均完整。
- 近 20 次识别共 29 页统计：正常页 markers 18–98、dropped 0–6（大页比例 1.9–9.5%，小页最高 18.2%）。

结论：DeepSeek OCR 偶发退化/截断（模型重复循环 + 漏项），阶段 2 只是忠实展示坏 OCR 结果。

## 决策

1. **退化检测（多信号，不再只看单一比例）**
   - `OcrMarkupParser.Parsed` 增加 `zeroAreaCount`、`duplicateCount`、`maxRepeatRun`
     （连续相同非空正文块最大长度；正常 0–1，问题页 255）。
   - `DeepSeekOcrClient` 解析 `pages[].finish_reason`，非空且非 `stop`/`end_turn` → 截断。
   - `Result` 增加 `degenerate`、`attempts`（保留旧构造兼容）。
   - 任一命中即退化：`finish_reason` 异常；`zeroAreaCount >= 8` 或 `maxRepeatRun >= 8`；
     `droppedCount >= 12`；`droppedCount >= 4 && droppedCount * 100 >= markerCount * 30`（小页比例兜底）。
2. **自动重试**
   - 仅退化且未达上限时重试，最多 `1 + maxRetries` 次（`maxRetries` 0..2，默认 1）。
   - **保持同一 purpose 重试**：默认 `rich_layout_recognition`；不切 `text_recognition`
     （text 无坐标、blocks 为空，会破坏结构化试卷/图片裁剪；text 模式 marker=0 不会触发退化判定）。
   - 多次结果择优：非退化优先 → `droppedCount` 少 → `blocks` 多。
   - 日志 `learn_ocr_degenerate`、`learn_ocr_retry`、`learn_ocr_attempt_summary`（不打印 token/请求体）。
   - `LearnAnalysisService` 页面识别与框重新识别均读取当前设置；最终退化/重试写入诊断
     `pipeline_note`（`ocr-degenerate`、`ocrAttempts=N`）。
3. **全局重试次数设置（默认 1，管理员前端选 0/1/2，对所有人生效）**
   - 迁移 `V20__learn_setting.sql`：`learn_setting(key, value, updated_at)`，初始化 `ocr_retries=1`。
   - `LearnSettingRepository` + `LearnSettingService`：缺省/非法回退 1，服务端校验 0..2。
   - 接口 `GET/PUT /api/learn/settings`（#73/#74），权限 `learn:configure`（Casbin 分配给 admin，不判断角色）；
     `/api/learn/capabilities` 增加 `canConfigure`。
   - 前端学习中心顶栏在 `canConfigure` 时显示「设置」，选择 0/1/2 保存，修改后下次 OCR 生效。
4. **历史坏数据**：不修改历史 OCR 结果；`e4635e17` 页已 analyzed 不能重新单页识别，
   可使用完整的 `2305a9c2`/`94456288` 或部署后新建/复制任务重新识别。

## 契约/代码改动清单

- 迁移：`app/src/main/resources/db/migration/V20__learn_setting.sql`
- 后端：`OcrMarkupParser`、`DeepSeekOcrClient`、`LearnAnalysisService`、`LearnProperties`（`ocr.maxRetries=1`）、
  `LearnSettingRepository`（新）、`LearnSettingService`（新）、`LearnSettingController`（新）、
  `LearnSettingView`（新）、`LearnSettingUpdateRequest`（新）、`LearnCapabilitiesView`、`LearnTextbookController`
- 权限：`security/src/main/resources/casbin/policy.csv`（`p, admin, learn, configure`）、
  `security/src/main/java/com/triagedeck/security/auth/PermissionService.java`
- 前端：`frontend/src/learn/api.ts`、`frontend/src/learn/LearnApp.tsx`、`frontend/src/learn/learn.css`、
  `frontend/src/shared/api/schema.d.ts`（openapi-typescript 重新生成）
- 文档：`docs/02b-contract.md`、`docs/api/openapi.yaml`
- 测试：`OcrMarkupParserTest`、`DeepSeekOcrClientTest`、`LearnSettingServiceTest`、`PermissionServiceTest`

## 测试计划

- `./gradlew :learn:test :security:test`
- `cd frontend && npm run build`
- 验证退化样本：`finish_reason=length`、零高度重复循环、高丢弃率判退化；正常页不误报；
  择优顺序；设置 0/1/2 校验与默认值；权限仅 admin 拥有 `learn:configure`。

## 替代方案

- 只改解析器/切题：OCR 原文已缺 B/C 选项，无效。
- 退化后改用 `text_recognition` 重跑：丢版式坐标、blocks 为空，结构化切题与图片裁剪全部失效。
- 只靠单一 25% 丢弃率：正常小页 18.2% 余量小，且漏掉零高度重复循环信号。
- 新增表/字段以外方案（配置文件）：需改挂载/部署脚本；V20 表更简单且无需下发配置。

## 后果

- 正面：OCR 偶发退化能自动重试恢复；最终退化在诊断可见；全局重试次数可管理员配置且默认保守（1 次额外调用）。
- 负面：退化页会多调用一次 OCR（成本略增）；需在服务器同步 Casbin 策略文件（新增 `learn:configure` 行）并执行 V20 迁移。

## 提交记录

- commit-id：`29b65fc`
- 提交信息：`T159(learn): OCR 退化检测与重试 + 全局重试次数设置`
