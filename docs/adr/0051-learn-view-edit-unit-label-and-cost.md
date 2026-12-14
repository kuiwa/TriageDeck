# ADR-0051 学习中心查看/编辑模式、放大、框修正、单元标签与识别成本

- 状态：已实施（仓库侧）
- 日期：2026-12-14
- 影响：`:learn`（`LearnUnitCatalog`、`AnnotationMerger`、`LearnAnalysisService`、任务 DTO/仓储）、
  `:ai`（`AiGateway`/`AiProperties`）、前端 `AnnotationCanvas`/`LearnApp`/`learn.css`、`V9__learn_task_unit_label.sql`、
  `application.yaml`、契约/OpenAPI/生成类型
- 依赖：ADR-0049（识别幂等与框修正）、ADR-0050（单元、红迹/OCR、模型选择）

## 背景

任务 #62–#67 反馈：

1. 上传后的图片看不清，需要能放大；
2. 默认应是查看模式，点编辑才进入，并可退出；
3. 拖动标注框即使不保存也立即生效（上一版 `persistBox` 松手即 PATCH）；
4. 识别框有时整体偏移到实际位置上方；
5. 英语教材新建任务时单元下拉不是 UNIT 1/2/3，而是前言/附录等内容；希望增加期中、期末、自定义；
6. 识别阶段出现约 0.30 元消耗且输出 token 很大。

## 决策

### 1. 图片放大与视口（#62）
- 标注区外层 `.annotator-viewport`（`overflow:auto`，最大高度 72vh），图片容器宽度按缩放比例（100%–300%，步进 25%）。
- 框仍按百分比定位，缩放后自动对齐；查看/编辑模式共用缩放工具栏，切图重置 100%。
- 查看模式 `touch-action:auto` 允许滚动；编辑模式 `touch-action:none` 保证拖拽绘制。

### 2. 查看 / 编辑模式（#63）
- `AnnotationCanvas` 新增 `mode: "view" | "edit"`，任务/图片切换后默认 `view`。
- 查看模式：只读（框无指针事件、无手柄），显示「编辑标注」按钮。
- 编辑模式：显示表单、拖拽新建/移动/缩放、删除；「退出编辑」丢弃草稿、选中与未保存的框调整。
- 外部「模型/结论」不变。

### 3. 框调整不自动保存（#64）
- 删除松手即保存的 `persistBox`；拖动/缩放仅更新本地 `pending` 预览。
- 只有点击「保存修改」才 `PATCH /annotations/{id}` 提交几何与文本；提供「撤销框调整」；切换选中/图片/退出编辑丢弃未保存预览。
- 保存后 `source` 仍按既有后端语义置为 `MANUAL`。

### 4. 框偏移上方修正（#65）
- 提示词明确坐标系：`y` 从整张图片最上沿起算（包含顶部留白），框上边紧贴题目首行，输出前复核是否覆盖批改痕迹。
- `AnnotationMerger.refineBox`：
  - 用框内/相交的 OCR 文本块首行 `y` 判断偏上：若首行比框上边低 >0.015 且偏移 ≤0.25，则按首行下移（保持框高，纠正整体上移）；
  - 与相交红迹簇取并集，保证批改痕迹在框内；并集高度/宽度超过原框 1.6/1.4 倍时放弃，避免框进相邻题。
- 新增 `AnnotationMergerTest` 覆盖下移、红迹扩展、过大增长保护。

### 5. 英语单元与特殊选项（#66）
- 根因：`LearnUnitCatalog` 把「前言 / 附录」等非单元根按序号回退，序号与 UNIT 编号冲突被 `putIfAbsent` 吞掉/错标；Starter Unit 与 UNIT 同号也会互相覆盖。
- 修复：只要根级存在带编号单元（`UNIT n` / `Starter Unit n` / `第N单元`），忽略非单元根；同号时按根顺序重新编号（标签保持原文）；没有带编号单元时才按根节点顺序回退。
- 新增 `V9__learn_task_unit_label.sql`：`learn_upload_task.unit_label varchar(64) not null default ''`（≤32 字约束）；
  `unit_no` 仍表示编号单元，`unit_label` 表示期中/期末/自定义文本，两者皆空=未知；新增 `unit_label` 到创建/查看 DTO 与仓库。
- 前端下拉增加「期中」「期末」「自定义」（文本输入，必填）与「未知」，保留教材单元列表。

### 6. 识别输出 token 过大（#67）
- 根因：DeepSeek `deepseek-flash` 思考模式默认开启且 effort=high，思维链 `reasoning_content` 计入输出 token；
  网关未传关闭参数、未限制 `max_tokens`、也未记录 usage。按官方价格（输出高峰 8 元/百万 token）0.30 元对应数万输出 token。
- 修复：
  - 对 DeepSeek 请求传递 `{"thinking":{"type":"disabled"}}`（非 DeepSeek 不传，避免 400）；
  - 新增 `app.ai.max-tokens`（环境变量 `AI_MAX_TOKENS`，默认 4096）写入请求 `max_tokens`；
  - 响应日志记录 `promptTokens/completionTokens/reasoningTokens/cacheHitTokens`（不打印请求/响应体与密钥）；
  - `AiGatewayTest` 用本地 HTTP server 断言请求体与 `max_tokens`。

## 契约 / 代码改动清单

| 文件 | 改动 |
|---|---|
| `frontend/src/learn/components/AnnotationCanvas.tsx`、`learn.css` | 缩放视口、查看/编辑模式、pending 框、撤销 |
| `frontend/src/learn/LearnApp.tsx`、`api.ts` | 单元特殊选项与自定义输入、`unitLabel` |
| `app/src/main/resources/db/migration/V9__learn_task_unit_label.sql` | `unit_label` 列与约束 |
| `learn/.../api/LearnTaskCreateRequest.java`、`LearnTaskView.java`、`.../service/LearnTaskService.java`、`.../repo/LearnTaskRepository.java` | `unitLabel` |
| `learn/.../service/LearnUnitCatalog.java` | 非单元根过滤与重号处理 |
| `learn/.../service/AnnotationMerger.java`、`LearnAnalysisService.java` | OCR/红迹锚定修正、提示词坐标说明 |
| `ai/.../AiGateway.java`、`AiProperties.java`、`app/.../application.yaml` | DeepSeek 禁用 thinking、`max_tokens`、usage 日志 |
| `docs/02b-contract.md`、`docs/api/openapi.yaml`、生成 `schema.d.ts`、`docs/db/schema-v1.md`、`docs/ops/learn-image-and-cost.md` | 契约与运维说明 |

## 测试计划

1. `./gradlew :learn:test :ai:test`
   - `LearnUnitCatalogTest`：忽略非单元根、Starter/UNIT 重号不冲突、原有中英文/回退用例；
   - `AnnotationMergerTest`：偏上框按 OCR 下移、红迹并集、增长保护；
   - `AiGatewayTest`：DeepSeek 请求含 `thinking.disabled` 与 `max_tokens=4096`，非 DeepSeek 不含 `thinking`；
   - `LearnSqlIT`（CI 有 Docker）：`unit_label` 落库读回。
2. `./gradlew build`；`cd frontend && npm run typecheck && npm run build`。
3. 手工：默认查看模式、缩放/滚动、编辑/退出、拖动不保存不落库、保存后生效、英语单元列表与期中/期末/自定义。

## 替代方案

- 拖动即保存改为“只保存坐标不更新文本”：仍会产生未确认改动，拒绝；改为显式保存。
- 用模型自报坐标做全局 y 补偿：没有可靠基准；改用 OCR/红迹锚定并加保护阈值。
- 将「期中/期末/自定义」塞进 `unit_no` 特殊数字：无法存自定义文本且破坏 1..99 语义，改为 `unit_label`。
- 对所有服务商都传 `thinking` 参数：非 DeepSeek 可能 400，拒绝；仅对 DeepSeek 域名发送。
- 直接把 `max_tokens` 设很小：可能截断 JSON；默认 4096 并允许配置，配合 thinking 关闭解决主要问题。

## 后果

- 正面：图片可放大查看；默认只读避免误改；调整框不保存不生效；框位置更贴合；英语单元下拉正确且支持期中/期末/自定义；识别阶段输出 token 显著下降（不再计思维链）。
- 负面：OCR/红迹锚定依赖 OCR 可用；开启编辑模式才能修改标注；`unit_label` 新增列需要迁移（V9 已提供）；DeepSeek 参数仅对其域名生效，其它服务商按原样请求。
- 未处理：框偏移的更大范围校准（题块检测）、旧任务的历史 unit_label 回填。

## 提交记录

- commit-id：`713cbad`（功能）；squash 合并 `38b04fb`（PR #87）
- 提交信息：`T62-67(learn): 查看/编辑模式、放大、框修正、单元标签与识别成本`
- 生产：CI `test` 与 CD 均成功；线上 `learn.kevivian.com` 资源为 `learn-4jtlt6Dg.js` / `learn-C6dVervO.css`，
  首页 200、`app.kevivian.com/actuator/health` 200（V9 迁移随启动执行）
