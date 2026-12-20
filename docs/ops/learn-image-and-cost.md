# 学习中心图片、识别成本与运维说明（任务 #57–#61）

本文汇总学习中心拍照要求、存储与容量、GitHub 额度/镜像清理、识别调用链与费用，以及红迹/OCR/模型选择的运维配置。

## 1. 照片清晰度要求（#57）

- 建议长边 **≥ 1600px**（发给模型前会自动缩到 2048 封顶，低于 1200px 前端会提示）；
- 正对拍摄、光线均匀、避免阴影与强烈倾斜；
- 红笔批改痕迹要能看清（不要用微信/QQ 转发后的压缩图）；
- 一页一张（见 §2），避免整张多页和超长截图。

## 2. 整张多页 vs 单页（#55）

**单页更准**。整版多页照片在缩到 2048 后每道题分到的像素更少，红叉/小字容易被下采样丢掉；同一调用里多题也容易漏框。
前端已在上传区提示「一页一张」，并对长边 <1200px 或宽高比 >3 的图片给出提示（不拦截上传）。

## 3. 图片存储与容量（#58）

- 文件路径：`${LEARN_UPLOAD_DIR:-/var/lib/triagedeck/learn}/<taskId>/<ordinal>.<ext>`，compose 挂命名卷；
  DB `learn_task_image` 只存相对路径与字节数。
- 上限：单张 ≤8MB（`LEARN_MAX_IMAGE_BYTES`），每任务 ≤14 张（`LEARN_MAX_IMAGES_PER_TASK`）。
- 容量估算：理论上限约 72MB/任务；实际手机照片多为 1–3MB，单任务约 10–30MB。
- 清理：删除任务会删任务目录与级联数据；当前没有自动保留期。磁盘紧张时可按 `learn_task_image.byte_size`
  统计大任务，再通过界面删除任务，或清空不再需要的上传卷（会失去对应任务图片）。

## 4. GitHub Actions 额度（#59 相关）

- 仓库 `kuiwa/TriageDeck` 是 **public**，账号是 **Free**。
- 公开仓库的标准 GitHub 托管 runner（`ubuntu-latest`）免费且**不计分钟**；Free 的 2000 分钟/月只约束**私有**仓库。
- 实测 2026-12 前两周：约 260 次 run、job 墙钟合计约 629 分钟，但实际计费分钟为 **0**。
- 会触发 run 的操作：push（CI）、CD 的 `workflow_run`（每次 main CI 成功后都会跑一次）、PR、手工 dispatch、定时任务。
- 若未来转为私有：Linux ×1、Windows ×2、macOS ×10，每个 job 向上取整；超出按分钟计费。
- 真正增长的是 GHCR 镜像：每次 main 推送都会新增 `:<sha>` 镜像（约 400–600MB）。已加入自动清理（§5）。

## 5. GHCR 镜像清理（2026-12-16 起为历史/备用）

> 2026-12-16 起镜像改推腾讯云 TCR 个人版（ADR-0072），日常 Gitee Go 与备用 GitHub `cd.yml` 均不再使用 GHCR；
> TCR 版本保留/清理请在腾讯云 TCR 控制台处理。以下 GHCR 清理脚本仅保留为手动/历史用途（当前 `cd.yml` 已不再调用）。

`scripts/cleanup-ghcr-images.sh` 在旧版 CD 的 `publish` job 中推送镜像后自动执行（`continue-on-error: true`）：

- 保留：带 `latest` 的版本、当前部署的 `:<sha>`、按 `created_at` 倒序最近 `KEEP_TAG_COUNT`（默认 10）个带 tag 的版本；
- 删除其余版本；失败只告警，不阻断部署；
- CD 优先使用可选 secret `GHCR_CLEANUP_TOKEN`，否则使用 `GITHUB_TOKEN`。
  若 `GITHUB_TOKEN` 缺少包删除权限，脚本打印原因并跳过，待人工处理。

手工预演/执行：

```bash
GH_TOKEN=<你的 PAT> GITHUB_REPOSITORY_OWNER=kuiwa IMAGE_TAG=<sha> \
  ./scripts/cleanup-ghcr-images.sh --dry-run
GH_TOKEN=<你的 PAT> GITHUB_REPOSITORY_OWNER=kuiwa IMAGE_TAG=<sha> \
  ./scripts/cleanup-ghcr-images.sh
```

如需 CD 自动删除生效且默认 token 无权限：在仓库 Secrets 增加 `GHCR_CLEANUP_TOKEN`（fine-grained PAT，
具备包读取/删除权限）。

## 5.1 识别输出 token 过大（#67 根因与修复）

- 根因：DeepSeek `deepseek-flash` **思考模式默认开启、effort=high**，会先输出 `reasoning_content`，
  该部分计入输出 token（官方价格输出高峰 8 元/百万 token）。此前 `AiGateway` 未关闭思考模式，
  也未限制 `max_tokens`、未记录 usage，导致识别阶段出现 0.30 元级别消耗且大部分是输出。
- 修复：对 DeepSeek 域名请求传 `{"thinking":{"type":"disabled"}}`；`app.ai.max-tokens`
  （`AI_MAX_TOKENS`，默认 4096）写入 `max_tokens`；日志打印
  `action=ai_gateway_usage model=... promptTokens=... completionTokens=... reasoningTokens=... cacheHitTokens=...`。
- 验证：重新识别一次试卷后查看日志，`reasoningTokens` 应为 0，`completionTokens` 应回到正常 JSON 长度；
  如仍偏大，可调低 `AI_MAX_TOKENS` 或检查模型是否仍处于思考模式。

## 6. 识别调用链与费用（#60）

当前**不是 DeepSeek OCR 接口**，而是每张图调用一次视觉模型 `chat/completions`：

1. `POST /api/learn/tasks/{id}/images` 原图落盘（不压缩、不改写）；
2. `POST /api/learn/tasks/{id}/analyze?modelId=` 异步执行；
3. 每张图：`LearnImagePreprocessor`（EXIF 转正 + 长边 2048）→ 红迹规则 + DeepSeek OCR（若配置）→
   `AiGateway#describeImage` 以 data URL 调 `{AI_BASE_URL}/chat/completions`（视觉模型）；
4. 模型 JSON → `ModelAnnotationParser` → `AnnotationMerger`（红迹/OCR 合并）→ `pg_trgm` 召回章节 →
   事务内整批替换 `source=MODEL` 标注；
5. 生成总结/阶段汇总再各调用一次文本模型。

费用：3 张图 ≈ 3 次多模态单图调用（token 取决于模型单价） + 可选 OCR 按页计费
（DeepSeek OCR 文档约 1.5 元/1000 页，返回文本与 0–1000 归一化坐标，但不判断对错） + 总结文本调用。
接入 OCR 后，文字/坐标识别走按页计费的 OCR，模型只做判定（后续可进一步裁剪题块降低图片 token）。

## 7. 红迹规则与 OCR 运维配置

| 环境变量 | 默认 | 说明 |
|---|---|---|
| `LEARN_RED_INK_ENABLED` | `true` | 红迹规则开关（纯 Java 像素扫描，无额外成本） |
| `LEARN_RED_INK_MAX_EDGE` | `1024` | 红迹检测前缩放长边 |
| `LEARN_OCR_ENABLED` | `true` | OCR 总开关 |
| `LEARN_OCR_BASE_URL` | `https://api.deepseek.com` | OCR 服务地址；脚本会补 `/v1/tools/ocr` |
| `LEARN_OCR_API_KEY` | 空 | 留空且 `AI_BASE_URL` 为 `api.deepseek.com` 时自动复用 `AI_API_KEY` |
| `LEARN_OCR_PURPOSE` | `rich_layout_recognition` | DeepSeek OCR 的 purpose（返回带坐标标记的版面结构；ADR-0055） |
| `LEARN_OCR_TIMEOUT` | `180s` | 单次 OCR 超时 |

合并规则：页面检出红迹时丢弃无红迹覆盖的模型框、未覆盖红迹补候选（置信度 0.55，前端黄色「待确认」）；
页面没有红迹或检测不可用时不过滤模型框；框内 OCR 文本覆盖题干。

## 8. 多模型选择（ADR-0050 §0.4）

- 默认模型来自旧键 `AI_BASE_URL / AI_API_KEY / AI_MODEL / AI_VISION_MODEL`（id = `default`）。
- 追加服务商：在 `application.yaml` 的 `app.ai.models` 添加条目，或通过环境变量配置对应条目的
  `base-url / api-key`；key 为空的条目不会出现在前端。
- 当前仓库已带 `siliconflow` 条目模板：设置 `SILICONFLOW_API_KEY` 后重启 app 即会出现。
- `GET /api/learn/models` 只返回 `id/label/textModel/visionModel`，不含 base-url 与密钥；
  前端学习中心顶栏下拉，`localStorage` 只保存 `modelId`。
- 识别/总结/阶段汇总支持 `?modelId=`；识别所选模型无视觉模型时返回 400。

## 9. 自训练题块检测评估（#61）

预训练 YOLO/RT-DETR 的 COCO 类别没有「错题/红叉」，直接推理无意义；有效方案需要自备 200–500 张标注试卷
微调题块检测，再与红迹规则/OCR 组合，并引入 Python 运行时或 ONNX 依赖。本轮先上线零依赖的红迹 + OCR，
待积累真实修正样本后再单独评估。
