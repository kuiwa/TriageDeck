# ADR-0041 学习中心教材上传：后台任务、100MB 上限与扫描件识别

- 状态：已实施并上线（CI 绿；生产验证通过）
- 日期：2026-12-11
- 影响：`:learn` 模块（任务表/仓库/服务/控制器/解析器）、学习中心前端「教材知识库」、
  契约 §1.6 与 §3 #55–#58、OpenAPI 与生成类型、`applications.yaml` multipart、
  宿主机 nginx learn 站点
- 依赖：ADR-0037（学习中心）、ADR-0039（教材导入与 docx/pdf 解析）

## 背景

任务 #41：管理员上传 57.1MB 的 PDF，`POST /api/learn/textbooks/parse` 返回
`413 Content Too Large`。

核查出四层限制，且层层都比预期小：

| 层 | 现值 | 结果 |
|---|---|---|
| 宿主机 nginx `triagedeck-learn.conf` | `client_max_body_size 40m` | **413 + HTML 错误页**（用户看到的） |
| Spring multipart | `max-file-size 20MB` / `max-request-size 40MB` | 400 `VALIDATION_FAILED` |
| `app.learn.max-document-bytes` | 20MB | 400 |
| 解析实现 | `file.getBytes()` 整本进堆 + 同步阻塞 HTTP 线程 | 慢、可能超时或 OOM |

服务器总内存 3.7GB、可用约 1.1GB，同步解析 100MB 文档既会占满请求线程，也可能把整个
JVM 拖垮；解析一旦失败，前端只拿到一个泛化的 400，看不到失败原因。

用户确认：上限放宽到 **100MB**；扫描版 PDF 本期只给清晰错误（OCR 后续另立 ADR）；
上传/解析必须能像「任务」一样查看进度。

## 决策

### 1. 解析改为后台任务（新表 `learn_textbook_job`）

- `POST /api/learn/textbook-jobs`（`learn:curate`）只做两件事：流式落盘 + 建任务行，
  返回 **202** 与任务视图；解析在虚拟线程上执行。
- 进度写 `learn_textbook_job.progress`（0..100），状态 `PENDING → PARSING → READY/FAILED`；
  失败原因写 `message`（可直接展示给管理员）。
- 前端轮询 `GET /api/learn/textbook-jobs/{id}`，`READY` 时返回草稿（`textbook` + `chapters` + `warnings`）。
- `GET /api/learn/textbook-jobs?limit=` 返回最近任务，`DELETE` 删除任务与草稿。
- **移除** `POST /api/learn/textbooks/parse`：同一件事不保留两条路径（同步版必然超时/OOM）。

### 2. 原文件流式落盘，解析结束即删

- `LearnUploadStore#saveStream` 按 64KB 缓冲拷贝并计数，超 `maxDocumentBytes` 立即中断并删文件；
  路径为 `learn-data/textbook-jobs/<jobId>/source.<ext>`，不信任客户端文件名。
- 草稿（JSON 文本）写库，原文件在解析完成（成功或失败）后删除：避免上百 MB 文件常驻卷。
- 启动恢复：`PARSING` 超过 30 分钟置 `FAILED`（服务重启中断）；`textbook-jobs/` 下超过 1 小时的
  残留文件一并清理。

### 3. 解析器加固（内存与可诊断性）

- PDF 改 `Loader.loadPDF(Path)`（内存映射）并**两遍扫描**：第一遍只做字号直方图求中位数，
  第二遍建块，避免把全量行对象留在堆里；按页回报进度。
- **扫描件识别**：可提取文字 < 50 字且页数 > 1 → `FAILED`，
  message「该 PDF 没有可提取的文字（可能是扫描图片），请改用带文字层的 PDF 或先转成 .docx」。
  不做 OCR：需要视觉模型逐页调用，成本与延迟都另需评估。
- `.docx` 累计正文超过 800 万字 → `FAILED` 并提示拆分（防止体积在解压后放大）。
- 进度节流：库内只在进度增加 ≥5 时更新，避免每页一次 UPDATE。

### 4. 上限统一为 100MB

| 层 | 新值 |
|---|---|
| `app.learn.max-document-bytes` / `LEARN_MAX_DOCUMENT_BYTES` | 100MB |
| Spring `max-file-size` / `max-request-size` | 100MB / 120MB |
| nginx learn 站点 `client_max_body_size` | 120m |

图片仍按 8MB（单张）/ 9 张（每任务）限制，教材 JSON 导入仍为 8MB，均不变。
顺带修正契约 #34 中过期的「请求体默认 2MB」（实现与 §1.6 均为 8MB）。

### 5. 前端

- 选 `.docx/.pdf` 前本地校验 100MB，超限直接提示，不发请求。
- 建任务后每 1.5s 轮询，展示进度条与状态；`READY` 自动填入草稿 JSON，`FAILED` 显示原因并可重试。
- 「最近上传任务」列表展示文件名/大小/状态/时间，可删除；非 admin 界面不变。
- `413` 统一映射为「文件过大，请压缩或拆分后重试」，不再只显示 `HTTP 413`。

## 契约 / 代码改动清单

- `V6__learn_textbook_job.sql`：新表与索引。
- `LearnTextbookJobStatus`、`LearnTextbookJobRepository`、`LearnTextbookJobService`、
  `LearnTextbookJobView`、`LearnTextbookJobDetail`（新增）。
- `LearnTextbookParseService`：改为读 `Path` + 进度回调；`DocxTextbookParser` / `PdfTextbookParser` 同上。
- `LearnUploadStore`：`saveStream` / `resolveJobFile` / `deleteJobDir` / `textbookJobsRoot`。
- `LearnTextbookController`：`#52` 下线，新增 `#55`–`#58`。
- `LearnProperties.maxDocumentBytes` 默认 100MB；`application.yaml` multipart 100/120MB。
- `deploy/nginx/triagedeck-learn.conf`：`client_max_body_size 120m`。
- 前端 `learn/api.ts`、`LearnApp.tsx`、`styles.css`。

## 测试计划

- `PdfTextbookParserTest`：扫描件（仅有图片/无文字层）→ `ScannedPdfException`；进度回调单调不减；页数上限不变。
- `DocxTextbookParserTest`：进度回调到 100；正文超限 → `TextTooLargeException`。
- `LearnTextbookJobServiceTest`：成功路径 `PENDING→PARSING→READY`、草稿可解析、原文件删除；
  失败路径 `FAILED` 且消息可读；删除任务清理文件。
- `LearnTextbookJobControllerTest`：创建返回 202、非 docx/pdf → 400、非法 id → 404。
- `LearnSqlIT`：新迁移可在 postgres:16 上执行。
- 构建：`./gradlew :learn:test`、`npm run typecheck && npm run build`。

## 替代方案

- **只调大 nginx 与 multipart，保持同步解析**：100MB 在 1.1GB 可用内存下同步解析，
  请求线程被占满且失败无进度可查，拒绝。
- **放入 Kafka 异步队列**：解析是一次性、低并发、需要即时反馈的管理员操作，
  引入事件与重试成本高于收益，拒绝。
- **把解析放到独立 worker 服务**：多一个部署单元，当前规模不需要，拒绝。
- **接受扫描件并立即 OCR**：需视觉模型逐页调用，耗时与费用不可控，本期只给明确错误。
- **保留同步 `/textbooks/parse` 兼容**：两条路径维护成本高且同步版必然超时，直接移除。

## 后果

- 正面：100MB 文档可上传；解析不再占用 HTTP 线程；进度与失败原因可见；大文件不常驻磁盘；
  扫描件得到可操作提示。
- 负面：多一张表与一组端点；任务行需要清理（提供删除与启动清理）。
- 未处理：OCR（扫描件）；老 `.doc`；教材版本对比。

## 生产验证（2026-12-11）

- 镜像 tag `9c7b4f60d04093b3eb13818781d2cd10e23adeff`，app 容器 healthy，`https://learn.kevivian.com/` 200。
- 匿名请求任务端点返回 401（不再是 413/404）。
- admin 实测 1KB docx：`POST` 202 → `PARSING 5` → `READY 100`（1 章）→ 删除 200 → 列表为空。
- admin 实测 **26MB** docx（旧上限 20MB 会 400）：202 → READY；`textbook-jobs/` 目录为空，原文件已删。
- 仍待人工：服务器 nginx learn 站点仍是 `client_max_body_size 40m`，
  需改为 `120m` 才能真正收下 57MB 文件（命令见下）。仓库内配置已更新。

### nginx 更新命令（服务器，需要 sudo）

```bash
ssh <deploy 用户>@<服务器>
sudo sed -i 's/client_max_body_size 40m;/client_max_body_size 120m;/' \
  /etc/nginx/sites-available/triagedeck-learn
sudo nginx -t && sudo systemctl reload nginx
```

或先 `./scripts/sync-server-repo.sh`（服务器 `/opt/triagedeck` 对齐 main）后重跑
`sudo ./scripts/install-reverse-proxy.sh --learn-domain learn.kevivian.com`（会顺带续证书）。

## 提交记录

- commit-id：`9c7b4f6`（squash 合并；分支提交 `bb83855`）
- 提交信息：`learn(enhance): 教材上传改为后台任务，上限放宽到 100MB (#66)`
