# ADR-0050 学习中心任务单元/题型、红迹与 OCR、模型选择、移动端与镜像清理

- 状态：已实施（仓库侧）
- 日期：2026-12-14
- 影响：`:learn`（任务/标注/分析/总结/阶段汇总）、`:platform`（`ModelGateway`）、`:ai`（多模型路由）、
  前端学习中心、`app/src/main/resources/application.yaml`、`V8__learn_task_unit.sql`、
  `.github/workflows/cd.yml`、`scripts/cleanup-ghcr-images.sh`
- 依赖：ADR-0037（学习中心）、ADR-0042（视觉模型 OCR）、ADR-0045（题干召回）、ADR-0049（识别幂等与置信度）

## 背景

任务 #51 已交付（ADR-0049）。#52–#61 提出：

- #52 手机端上传后图片把页面拉宽；
- #53 新建任务时按孩子档案级联选择年级/学科/出版社/版本，并必选单元（含「未知」）；
- #54 总结需要「知识点 + 题型」双维度，阶段汇总能识别薄弱单元与薄弱题型；
- #55 整张多页 vs 单页拍摄对准确率的影响；
- #57–#60 清晰度要求、存储与容量、GHCR 镜像清理、当前识别链路与成本；
- #61 红迹规则 + OCR，以及是否值得用自训练题块检测（本轮只做前两者）；
- 前端需要区分自动标注与手动标注；
- 服务器 `AI_API_KEY` 已切回 DeepSeek，希望前端可切换模型并便于以后扩展。

## 决策

### 1. #52 移动端适配（纯 CSS）

`.learn-split > *` 与标注区域加 `min-width: 0` / `max-width: 100%`，标题栏允许换行，
≤900px 表单控件占满一行，≤600px 缩小卡片内边距。不改布局结构。

### 2. #53 任务↔教材/单元

- `V8__learn_task_unit.sql`：`learn_upload_task.unit_no smallint`（1..99，null = 用户选「未知」）。
  教材仍由 `grade_id → learn_child_grade(subject, grade, publisher, edition)` 与唯一键推导，**不加 `textbook_id`**。
- `GET /api/learn/tasks/units?gradeId=`：按教材根级章节生成选项；英文识别 `UNIT n` / `Starter Unit n`，
  中文识别 `第N单元`；识别不到结构时按根节点顺序编号并使用原标题（不假装是单元）。
- 前端「新建作业任务」改为档案驱动的四级级联 + 必选单元下拉（含「未知」），选项只来自孩子档案，
  没有对应教材时提示先导入教材或选「未知」。

### 3. #54 标注题型与双维度总结

- `V8` 给 `learn_annotation` 加 `question_type varchar(32) not null default '未分类'`，
  字典：`选择/填空/计算/解答/阅读/写作/听力/实验/其他/未分类`；旧数据为「未分类」，不追溯猜测。
- 模型提示词要求 `questionType`，解析层归一化；手工标注请求同样可填。
- 单任务总结改为四节：`## 错题概览`、`## 知识点定位`、`## 题型维度`、`## 学习建议`（保留既有标题避免破坏旧测试）。
- 阶段汇总在 Java 侧先做确定性聚合（按 `chapterPath` 首段=单元、按 `questionType` 计数），
  把数字与清单喂给模型，模板降级同样输出「薄弱单元与知识点」「薄弱题型」。
- 分数/得分率本期不做（没有稳定总分来源）。

### 4. #55 拍摄引导

上传区提示「一页一张、长边至少 1200px」；上传前用 `createImageBitmap` 检查尺寸与宽高比
（<1200px 或长截图 >3:1）给出提示，**只提示不拦截**。后端不改。

### 5. #61 红迹规则与 OCR（零新依赖、零新容器）

管线：`LearnImagePreprocessor`（EXIF 转正 + 长边 2048）→ 同时做三件事：

1. `RedInkDetector`：抽样到 ≤1024，红色像素判据 `r≥80 && r−max(g,b)≥40 && r≥1.35g && r≥1.35b`，
   4×4 栅格连通域（显式队列 BFS），过滤「红像素占比 <0.0002」与「包围盒占页 >55%」，再按 2% 间隙聚簇。
2. `DeepSeekOcrClient`：`POST {ocr.base-url}/v1/tools/ocr`，multipart（`file` + `purpose`），
   用 `java.net.http` 手动拼包；`OcrMarkupParser` 解析 `<｜ref｜>/<｜box｜>` 的 0–1000 坐标并归一到 0..1。
   `LEARN_OCR_API_KEY` 为空且 `AI_BASE_URL` 是 `api.deepseek.com` 时自动复用 `AI_API_KEY`，服务器无需新增键。
3. 视觉模型判定（既有）。

`AnnotationMerger` 合并：页面检出红迹时丢弃与红迹不相交的模型框、把未覆盖的红迹补为候选
（`label=疑似错题（红迹标记）`、confidence 0.55、题型未分类）；页面没有红迹或检测不可用时不 过滤
（保护铅笔/蓝笔批改）。所有框的题干用框内 OCR 文本覆盖；最后复用解析器的去重/排序/上限规则。
题块检测（自训练 YOLO/RT-DETR）与 Python 容器**不在本轮**：COCO 预训练没有错题类别，需样本与新依赖批准。

### 6. 模型选择（前后端可切换、可扩展）

- `app.ai.models` 列表 + `app.ai.default-model-id`；旧 `base-url/api-key/model/vision-model`
  自动合成 `id=default` 的默认模型。`app.ai.models` 中 `api-key` 或 `base-url` 为空的条目自动不出现。
- `platform` 新增 `ModelOption`，`ModelGateway` 增加带 `modelId` 的默认方法重载，兼容现有实现与测试桩。
- `AiGateway` 按 `modelId` 路由到对应 base-url/key/模型；`GET /api/learn/models` 只返回
  `id/label/textModel/visionModel`（绝不下发 base-url 与 key）。
- 识别/总结/阶段汇总接口接受可选 `modelId`，非法或识别时无视觉模型返回 400；前端学习中心顶栏下拉，
  `localStorage` 只保存 `modelId`。控制台本期不改，后续复用同一注册表。

### 7. #52 配套：自动/手动标注区分

画布上 `MODEL` 用蓝色虚线 + `AI` 徽标（低置信度黄虚线「AI·待确认」），`MANUAL` 用绿色实线 + `手工` 徽标；
增加图例；列表左侧按来源着色。拖动/缩放模型框后后端既有逻辑会把它置为 `MANUAL`，颜色自然变成绿色。

### 8. #59 GHCR 镜像清理

新增 `scripts/cleanup-ghcr-images.sh`（`curl + jq`，无新 action）：分页列出包版本，保留 `latest`、
当前部署 `IMAGE_TAG`、按创建时间倒序最近 `KEEP_TAG_COUNT`（默认 10）个带 tag 的版本，其余删除；
支持 `--dry-run`；删除失败只告警并继续。CD 的 `publish` job 在推送镜像后执行该脚本
（`continue-on-error: true`），优先使用可选 secret `GHCR_CLEANUP_TOKEN`，否则 `GITHUB_TOKEN`。
若令牌缺少包删除权限，脚本会跳过并打印原因，不阻断部署。

### 9. GitHub Actions 额度结论（写入运维文档）

仓库是 public、账号 Free：标准 hosted runner 在公开仓库免费且不计分钟；本月实测 260 次 run、
墙钟约 629 分钟，但计费为 0。真正增长的是 GHCR 镜像，按 §8 清理。

## 契约 / 代码改动清单

| 文件 | 改动 |
|---|---|
| `app/src/main/resources/db/migration/V8__learn_task_unit.sql` | `unit_no`、`question_type` 与检查约束 |
| `learn/.../api/LearnTaskCreateRequest.java`、`LearnTaskView.java`、`LearnAnnotationView.java`、`LearnAnnotationRequest.java` | 新增字段 |
| `learn/.../api/LearnUnitView.java`、`LearnModelsView.java`、`LearnModelController.java`（新） | 单元与模型端点 DTO/控制器 |
| `learn/.../api/LearnTaskController.java`、`LearnSummaryController.java`、`LearnStageReportController.java` | units 端点、可选 `modelId` |
| `learn/.../service/LearnUnitCatalog.java`、`QuestionTypes.java`（新） | 单元标题解析与题型归一 |
| `learn/.../service/RedInkDetector.java`、`OcrMarkupParser.java`、`DeepSeekOcrClient.java`、`AnnotationMerger.java`（新） | 红迹规则、OCR 解析/客户端、合并 |
| `learn/.../service/LearnAnalysisService.java`、`LearnTaskService.java`、`LearnSummaryService.java`、`LearnStageReportService.java` | 管线接入、单元校验、双维度、modelId |
| `learn/.../repo/LearnTaskRepository.java`、`LearnTextbookRepository.java`、`LearnChildRepository.java` | 新列与新查询 |
| `learn/.../config/LearnProperties.java`、`app/src/main/resources/application.yaml` | 红迹/OCR/模型注册表配置 |
| `platform/.../model/ModelOption.java`、`ModelGateway.java`；`ai/.../AiProperties.java`、`AiGateway.java` | 多模型端口与实现 |
| `frontend/src/learn/LearnApp.tsx`、`api.ts`、`components/AnnotationCanvas.tsx`、`learn.css` | 级联/单元、模型下拉、上传提示、题型、来源样式、移动端 |
| `docs/02b-contract.md`、`docs/api/openapi.yaml`、`docs/api` 生成物 | 字段、端点与参数 |
| `scripts/cleanup-ghcr-images.sh`、`.github/workflows/cd.yml` | GHCR 清理 |
| `docs/ops/learn-image-and-cost.md`（新） | #57–#61 调查与运维说明 |

## 测试计划

1. `./gradlew :learn:test :ai:test`
   - `LearnUnitCatalogTest`：中文/英文/回退/空；`RedInkDetectorTest`：红叉检出、灰度、整页红框、噪点、禁用；
   - `OcrMarkupParserTest`：坐标标记解析、纯文本、空输入、越界；`AnnotationMergerTest`：红迹过滤/补候选/无红迹不过滤/OCR 覆盖题干；
   - `DeepSeekOcrClientTest`：复用 DeepSeek key、其它服务商不复用、显式 key 优先、开关禁用；
   - `AiGatewayTest`：默认+自定义模型列表、空 key 过滤、默认模型选择、未知 modelId；
   - `LearnSqlIT`：`unit_no` / `question_type` 与模型标注清理（CI 有 Docker 时执行）。
2. `./gradlew build`；`cd frontend && npm run typecheck && npm run build`。
3. 手工：新建任务（默认值 + 单元必选）→ 上传（尺寸提示）→ 识别（题型 + 红迹/OCR）→ 总结两维度 →
   阶段汇总薄弱单元/题型；375px 设备模式无横向滚动；切换模型下拉。

## 替代方案

- 用 `learn_upload_task.textbook_id` 直接绑定教材：可由 `grade_id` 推导，再加一列会重复并易漂移，拒绝。
- 旧标注按规则猜题型：猜错比「未分类」更糟，拒绝；由模型/用户补。
- 引入 Python FastAPI + YOLO/RT-DETR 容器：需要新语言运行时、镜像体积与标注样本，本轮不做。
- 红迹规则作为唯一判据：对铅笔/蓝笔/电子批改会漏检，只作为过滤证据。
- 前端直连 DeepSeek OCR 或多模型 API：会暴露 key 且无法审计，全部走后端。

## 后果

- 正面：任务与教材单元可追溯；总结/阶段汇总具备题型维度；误报与漏报分别被红迹过滤与补候选改善；
  OCR 文本提升题干与章节召回；模型可配置可切换；旧镜像不再无限堆积；移动端可用。
- 负面：OCR 按页计费（约 1.5 元/1000 页），未配置 key 时自动关闭；红迹规则对非红笔批改无效；
  前端“拖动即变手工”会改变来源标记（属既有语义）；本地无 Docker 时 `LearnSqlIT` 跳过。
- 未处理：自训练题块检测、红迹规则与 OCR 误报的线上量化统计、阶段汇总的分数波动维度。

## 提交记录

- commit-id：`12844ad`（功能）、`74f79cc`（ADR 回填）；squash 合并 `208cb593`（PR #85）
- 提交信息：`T52-61(learn): 任务单元与题型、红迹/OCR、模型选择、移动端与镜像清理`
- 生产：CI `test` 与 CD 均成功；CD 的 `Prune old container image versions` step 成功；
  `learn.kevivian.com` 的 JS/CSS 哈希（`learn-WVozc7fo.js` / `learn-B4hWDgBX.css`）与本地构建一致，
  首页 200、`app.kevivian.com/actuator/health` 200（V8 迁移随启动执行）
