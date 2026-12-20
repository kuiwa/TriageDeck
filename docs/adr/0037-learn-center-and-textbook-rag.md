# ADR-0037 学习中心 learn.kevivian.com（错题识别 + 教材知识库 RAG）

- 状态：已实施（仓库侧）
- 日期：2026-12-10
- 影响：新增 `:learn` 模块；迁移 `V5__learn.sql`（12 张表 + `pg_trgm`）；`ai` 模块暴露 `ModelGateway`；`security`（`learner` 角色、`learn` 权限、`/runtime-config.js` 增 `learnUrl`）；前端新增 `learn/index.html` 入口；Keycloak 自助注册；nginx 新增 learn 站点；compose 新增上传卷
- 依赖：ADR-0001（Casbin）、ADR-0028（游客只读）、ADR-0034/0035（`site` 模块先例）、ADR-0036（共享 `Modal`）

## 背景

任务 #34 要求在官网增加入口，跳转到 `learn.kevivian.com`，面向家长 / 老师 / 学生提供：

1. 注册与登录；
2. 选择孩子所在年级、教材；一个用户多个孩子，一个孩子多个年级但只有一个生效；
3. 拍照上传已批改的试卷/作业，以「任务」形式管理并显示进度；
4. 点击分析后识别错题，在原图上逐项标注，允许删除或修改标注；
5. 点击总结得到「错题是什么 / 对应教材哪一章哪个知识点 / 学习建议」；
6. 查看历史记录；
7. 通过时间窗口或勾选批量汇总，给出阶段性结论（进步、重复错误、需加强）。

追加要求：**教材需要整理上传，作为 RAG 或数据库资料，用于定位错题章节与学习建议。**

约束（AGENTS.md）：

- 单进程模块化单体，前端产物打进同一个 jar；
- 不允许新增依赖，不允许换中间件；
- 跨模块只允许领域事件、注解、显式只读接口；
- 配置默认值随镜像发布，服务器覆盖放在专门目录。

## 决策

### 1. 同一 jar 内的新模块 `:learn`

- 新增 Gradle 模块 `:learn`（依赖 `platform`、`security`），由 `:app` 聚合；`Dockerfile` 增加 `COPY learn learn`。
- 前端新增 Vite 入口 `learn/index.html`，产物落在 `classpath:/static/learn/`，由 nginx 在 `learn.<域名>` 直接反代。
- 接口前缀 `/api/learn/**`，所有 Controller 方法标注 `@RequirePermission("learn", …)`。
- 模块边界（ArchUnit）：`learn` 不得依赖 `alert/audit/ai/notify/site`；`api` 不得依赖 `repo`。

### 2. 教材检索：`pg_trgm` 召回 + 模型重排（不引入 pgvector）

- 官方 `postgres:16` 镜像自带 `pg_trgm`，`V5` 里 `create extension if not exists pg_trgm`。
- 切片表 `learn_textbook_chunk.content` 建 `gin (content gin_trgm_ops)`；召回用
  `similarity(content, :q) + (content ILIKE :like ? 0.35 : 0)` 排序，取 Top `app.learn.recall-limit`（默认 8）。
- 模型只允许引用召回候选里的章节 / 知识点 id；越界或解析失败时回退到最高相似度候选与模板总结。
- 为什么不是 pgvector：需要换镜像、增加 `CREATE EXTENSION vector`、新增 embeddings 调用与配置键；
  本项目的真实语料规模（单学科教材切片数千条）用 trigram + 重排已足够，复杂度与运维成本更低。
  中文 trigram 召回偏弱的风险已知，后续切 pgvector 只需替换 `LearnRetrievalService` 的召回实现。

### 3. 视觉识别复用既有 AI 配置

- `platform` 新增只读端口 `ModelGateway`（文本 + 图片），由 `ai` 模块的 `AiGateway` 实现，
  这样 `learn` 不需要 `implementation(project(":ai"))`（AGENTS §3）。
- 新增配置 `app.ai.vision-model`（env `AI_VISION_MODEL`）。未配置时：
  分析任务仍可执行，直接置 `ANALYZED` 且无模型标注，`errorMessage` 提示需人工标注；
  总结走模板降级（`degraded=true`）。
- 模型输出严格 JSON（归一化框 0..1、`label`、`errorType`）；解析时逐项校验坐标，
  非法项丢弃而不是整批失败。
- 明确边界：AI 只生成文本 / 标注建议，不写告警、不写审计、不改其它模块状态（AGENTS §2.1.8）。

### 4. 教材语料：仓库只带自编示例

- 仓库内置 `learn/src/main/resources/learn/corpus/demo-textbooks.json`：**自编**的三/四年级数学示例
  章节树、知识点与讲解，用于演示、测试与冷启动。
- 真实教材（人教版等）受版权保护，**不内置、不代为录入**；由管理员通过
  `POST /api/learn/textbooks/import`（`learn:curate`，仅 admin）导入已获授权的内容。
- 导入按 `(subject, grade, publisher, edition)` 幂等：UPLOADED 教材整体替换章节；
  BUILTIN 教材不可被导入覆盖、不可删除，避免示例被误改。
- `content` 为空时用「章节路径 + 知识点」合成切片，保证检索至少能按知识点名称命中。

### 5. 图片存储与访问

- 图片落盘到 `app.learn.upload-dir`（容器内默认 `/var/lib/triagedeck/learn`，compose 用命名卷），
  数据库只存相对路径；按 `taskId/序号.ext` 组织，删除任务时整目录清理。
- 启动时校验目录可创建且可写，不可写直接启动失败并打日志（不静默降级）。
- 读取必须带 Bearer：`GET /api/learn/tasks/{taskId}/images/{imageId}` 校验归属后流式返回，
  不暴露可猜的静态 URL；前端 fetch 成 blob 再 `URL.createObjectURL`。
- 限制：单张 ≤8MB（`spring.servlet.multipart.max-file-size` 同步收紧）、每任务 ≤14 张（ADR-0103 调整）、
  仅 jpeg/png/webp；上传或删除图片都会把任务重置为 `PENDING`。

### 6. 身份与权限

- 复用 Keycloak（`triagedeck-spa` 客户端）并开启自助注册（`registrationAllowed=true`，
  不要求邮箱验证，因为本项目没有 SMTP）；新用户默认获得 realm 角色 `learner`。
- `JwtRoleConverter.MANAGED_ROLES` 增加 `learner`；`PermissionService.ACTIONS` 增加
  `learn: read/write/curate`；策略：`learner` 与 `admin` 有 `read+write`，仅 `admin` 有 `curate`。
- **guest / viewer 没有 learn 权限**：游客只能看控制台的只读演示，不能进学习中心。
  > 2026-12-11 更正：`learner` 被加进 `default-roles-triagedeck` 后，guest 也继承到了 `learner`，
  > 公开凭据一度能写学习中心。已由 ADR-0040 在 `keycloak-init` 中把 guest 从默认角色摘除。
- 所有查询都按 JWT `sub` 限定归属（孩子、任务、图片、总结、阶段汇总），
  按 id 猜别人的数据一律 404。

### 7. 静态入口与 OIDC 回调（2026-12-11 修正）

- **`/learn/**` 必须匿名放行**：nginx 在 `learn.<域名>` 把 `/` 反代成 `/learn/index.html`，
  而 `SecurityConfig` 原先只放行 `/`、`/index.html`、`/landing/**`，导致首页直接 401。
  只放行静态入口；接口仍在 `/api/learn/**`，仍要求 Bearer 且要 `learn` 权限。
- **学习中心用独立的回调路径 `/learn/callback`**：`SpaWebConfig` 把它 forward 到
  `/learn/index.html`。若复用 `/callback`，forward 目标固定是控制台的 `index.html`，
  登录完成后会加载控制台 SPA。
- 学习中心使用自己的 `UserManager`（`src/learn/userManager.ts`）：控制台的 `userStore` 是
  InMemoryWebStorage（按 window 隔离），跨子域/跨入口既读不到用户、`redirect_uri` 也不对。
  不启用 iframe 静默续期，改为 access token 临近过期时用 refresh token 调 `signinSilent()`。
- 本地 dev 由 Vite 中间件把 `/learn/callback` 改写为 `/learn/index.html`。

### 8. 部署与入口

- nginx：`deploy/nginx/triagedeck-learn.conf`，`learn.<域名>` 只放行 `/`、`/learn/**`（SPA 资源）、
  `/assets/`、`/runtime-config.js`、`/api/learn/` 与 OIDC `/callback`，其余 404；
  `scripts/install-reverse-proxy.sh` 新增 `--learn-domain`（含独立证书 lineage）。
- `/runtime-config.js` 新增 `learnUrl`（`app.learn.site-url` / `APP_LEARN_URL`）：
  留空时官网不显示「学习中心」入口，避免指向必然 404 的地址。
- Keycloak 既有 realm 的注册开关与 `learner` 角色由 `keycloak-init` 用 kcadm 幂等补齐
  （`realm-export.json` 只在新库生效）。

## 契约 / 代码改动清单

| 文件 | 改动 |
|---|---|
| `docs/02b-contract.md` | §1.6 增加学习中心字段限制；新增 §1.7 字典；§2.12–2.23 十二张表；§3 #24–#51 端点；§5 增加 `learn` obj 与五行策略 |
| `docs/api/openapi.yaml` | 28 个 learn 路径 + 20 个 schema，`WhoAmI.roles` 增加 `learner` |
| `docs/db/schema-v1.md` | ER 与索引加入 learn 表 |
| `app/src/main/resources/db/migration/V5__learn.sql` | `pg_trgm` + 12 张表（唯一 SQL 副本） |
| `platform/.../model/ModelGateway.java` | 文本 / 视觉只读端口 |
| `ai/.../AiGateway.java` | 实现 `ModelGateway`，新增 `vision-model` 与图片消息 |
| `security/.../JwtRoleConverter.java` | `learner` 纳入管理角色 |
| `security/.../PermissionService.java`、`casbin/policy.csv` | `learn` 字典与策略 |
| `security/.../SecurityConfig.java` | `/api/learn/**` authenticated |
| `security/.../RuntimeConfigController.java` | 下发 `learnUrl` |
| `learn/` | 模块：`api`（10 个 Controller/DTO）、`service`（档案/教材/上传/分析/检索/总结/汇总/语料导入）、`repo`（4 个 JDBC 仓库）、`config` |
| `learn/src/main/resources/learn/corpus/demo-textbooks.json` | 自编示例教材 |
| `frontend/learn/index.html`、`frontend/src/learn/**` | 学习中心 SPA |
| `frontend/src/landing/**`、`stackDetails.ts` | 官网「学习中心」入口卡片 |
| `keycloak/realm-export.json`、`docker-compose.yml`（`keycloak-init`） | 自助注册 + `learner` 默认角色 |
| `deploy/nginx/triagedeck-learn.conf`、`scripts/install-reverse-proxy.sh` | learn 站点与证书 |
| `docker-compose.yml`、`compose.server.yml` | 上传卷、`LEARN_UPLOAD_DIR`、`AI_VISION_MODEL`、`APP_LEARN_URL` |
| `app/src/main/resources/application.yaml` | multipart 上限、`app.ai.vision-model`、`app.learn.*` |

## 测试计划

1. `./gradlew :learn:test`
   - 任务状态机：只允许 `PENDING/ANALYZED/FAILED → ANALYZING`；
   - 模板总结：空标注、错误类型聚合、无章节时回退到召回候选；
   - 阶段汇总：重复章节识别、无重复时的表述；
   - ArchUnit：模块边界与 `api → repo` 禁令。
2. `./gradlew :security:test`：`learner` 可读写、`viewer`/`guest` 403、`curate` 仅 admin；`runtime-config.js` 的 `learnUrl` 开关。
3. `./gradlew build` 全量；`cd frontend && npm run typecheck && npm run build`。
4. 手工：注册新账号（默认 `learner`）→ 建档 → 加孩子/年级 → 建任务 → 上传 2 张图 → 分析 → 改标注 →
   总结 → 历史 → 阶段汇总；再验证 guest 访问 learn 返回 403。

## 替代方案

- **独立服务/独立 compose**：与「单进程模块化单体」约束冲突，且要另建鉴权与部署流水线，拒绝。
- **pgvector 语义检索**：精度更好，但需要换镜像、加 embeddings 调用与配置；本期用 trigram + 重排，
  在 ADR 里记录切换点。
- **在 learn 内自建账号体系**：需要密码哈希、找回密码、邮件等依赖，与 Keycloak 已有能力重复，拒绝。
- **内置真实教材原文**：版权风险，拒绝；只带自编示例，真实教材由管理员上传授权内容。
- **把图片存数据库 bytea**：备份/体积/流式读取都更差，与现有「DB 存元数据 + 文件存卷」惯例不符，拒绝。
- **开放 guest 进 learn**：与「guest 只读演示」定位冲突，且自助注册已足够低门槛，拒绝。

## 后果

- 正面：学习中心与主站同一个 jar、同一套认证与审计基础设施；教材可导入并参与定位；
  无新依赖、无新中间件，部署只多一个 nginx 站点与一个卷。
- 负面：中文 trigram 召回精度有限；视觉识别质量取决于所选多模态模型；
  单任务分析是进程内虚拟线程，多实例下没有分布式队列（重启会把未完成任务置 FAILED）；
  教材导入是全量替换，大教材一次性写入会有较长事务。
- 未处理：教材文件（PDF/Word）解析（本期只接受结构化 JSON）、OCR 之外的版面分析、
  多实例任务队列、跨用户共享孩子（家长与老师协作）、阶段报告的导出。

## 提交记录

- commit-id：`c6c207a`（后端）、`4b10852`（前端）、`b3f44da`（部署）
- 提交信息：
  - `learn: 学习中心后端（档案/教材 RAG/任务/标注/总结/阶段汇总）`
  - `learn(frontend): 学习中心 SPA 与官网入口`
  - `learn(deploy): Keycloak 自助注册、learn 子域 nginx 与上传卷`
  - `cf1d14a`：`fix(learn): 放行 /learn/** 静态入口并改用独立 OIDC 回调`
