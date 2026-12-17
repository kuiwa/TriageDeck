# TriageDeck

> 告警分诊台 + 统一审计的控制台。单进程 Spring Boot 模块化单体，前端构建产物打进同一个 jar；
> Docker Compose 一键拉起 app / Keycloak / PostgreSQL / Kafka / Redis 五容器。

**分支状态**：`main` 已合并 v1 主体功能（T01–T13）与天气/控制台增强；CI 通过后由 CD 自动部署到生产（见 `docs/ops/cd-deployment.md`）。合并前请走一遍 [合并前检查清单](#12-合并前检查清单)。

---

## 1. 功能一览

| 能力 | 说明 | 前端入口 |
|---|---|---|
| 告警工作台 | 活动告警分页、严重度看板、按级别/来源/时间/关键词筛选 | 「活动告警」 |
| 告警详情 | 最新载荷、合并字段、事件时间线、清除状态 | 点击列表行 |
| 清除告警 | 幂等清除（重复清除返回已清除），写 `ALERT_CLEARED` 审计 | 列表 / 详情 |
| 历史告警 | 已清除告警分页与筛选 | 「历史告警」 |
| 告警上报 | 页面表单 + `POST /api/alerts/ingest` + Kafka 两条链路 | 「告警上报」 |
| 统一审计 | 时间线、按动作/结果/actor/时间筛选、CSV 导出 | 「审计时间线」 |
| 登录/登出审计 | 每 15s 采集 Keycloak Realm Events（LOGIN/LOGOUT/LOGIN_ERROR） | 「审计时间线」 |
| AI 自然语言查询 | 把问题映射为筛选条件并返回命中告警 | 「AI 查询」 |
| AI 告警简报 | SSE 流式生成分诊简报（真实 LLM，失败回退关键词规则） | 告警详情 |
| 认证与授权 | Keycloak OIDC + PKCE；Casbin 授权；`/api/whoami` 暴露权限 | 顶部账户区 |
| 静态演示模式 | `VITE_MOCK_MODE=true` 无需后端，适合纯静态托管 | — |

## 2. 架构

### 2.1 模块依赖（Gradle 模块）

```text
app → security, alert, audit, ai, platform, notify
alert → platform, security
audit → platform, security
ai → alert(只读接口 AlertReadPort), platform, security
notify → platform
platform → 无业务依赖（注解、事件总线、Kafka、错误、ID、时间）
```

- 跨模块只允许：领域事件、`@Auditable` 注解、显式暴露的只读接口；不允许 import 别的模块 Repository。
- 模块边界目前靠包结构 + 评审约束；每个模块都有 ArchUnit 测试（`*ArchitectureTest`）断言依赖方向。

### 2.2 请求链路

```text
Browser（SPA，Vite 开发或 jar 内静态资源）
  └─ Authorization: Bearer <access_token>
       └─ app: Spring Security(JWT 资源服务器) → Casbin 授权 → Controller → Service → Repository
                                                              └─ @Auditable 切面 → audit_event
```

### 2.3 消息链路

```text
                     ┌── alert.ingested ──→ 消费 → 指纹去重(insert ... on conflict) → alerts_active
外部设备 / 模拟器 ───┤
                     └── alert.cleared  ──→ 消费 → 状态迁移（活动 → 历史）
失败消息 → alert.ingested.dlt / alert.cleared.dlt
```

Kafka 单节点 KRaft。容器内 app 连 `kafka:9092`；宿主机工具连 `localhost:19092`（Homebrew Kafka 用 9092，两者并存）。

## 3. 技术栈

| 层 | 选型 |
|---|---|
| 后端 | Java 21、Spring Boot 3.5.x（虚拟线程）、Spring Data JPA、Flyway |
| 数据库 | PostgreSQL 16（JSONB、部分唯一索引） |
| 认证 | Keycloak 26（OIDC + PKCE），JWT 资源服务器 |
| 授权 | Casbin（jcasbin），策略在 `security/src/main/resources/casbin/policy.csv` |
| 消息 | Kafka（KRaft 单节点），spring-kafka |
| AI | OpenAI 兼容 Chat Completions（JDK HttpClient 直连）+ 关键词规则回退；Spring AI 依赖已预留未启用 |
| 前端 | React 19 + TypeScript + Vite + TanStack Query |
| 测试 | JUnit 5 + Spring Boot Test（以单测为主，含各模块 ArchUnit 边界测试）；Testcontainers 集成测试（`*IT`）待补 |

## 4. 目录结构

```text
.
├── app/                    Spring Boot 启动模块（配置、Flyway 迁移；前端产物由 Dockerfile 打入）
├── platform/               横切：@Auditable、@RequirePermission、事件总线、ApiError、TraceIds
├── security/               Spring Security + Casbin 授权
├── alert/                  告警摄入/去重/列表/详情/清除/历史
├── audit/                  审计写入、Keycloak 事件采集、查询、导出
├── ai/                     自然语言查询、简报 SSE、LLM 网关
├── notify/                 通知
├── tools/device-simulator/ 告警模拟器（不参与应用运行）
├── frontend/               React SPA + 官网首页（Vite 双入口：index.html / landing/index.html）
├── keycloak/               realm-export.json（realm、客户端、演示账号）
├── scripts/                start-stack / start-frontend / Kafka 造数 / 建 topic / 装反代
├── deploy/nginx/           服务器 HTTPS 反代配置（app.kevivian.com → app/keycloak；kevivian.com → 官网首页）
├── docs/                   需求、契约、设计、LLD、ADR、任务与追溯
├── Dockerfile              多阶段构建（Gradle → bootJar → JRE）
├── docker-compose.yml      手工启动（本机开发 / 服务器手工运维）：全栈一条命令
└── compose.server.yml      服务器部署入口（GitHub CD 也用这个）：include 上面的文件并覆盖服务器差异
```

## 5. 快速开始

### 5.1 全栈容器（推荐）

```bash
cp .env.example .env
# 编辑 .env：把 change-me-* 换成你的值（DB 口令、Keycloak 管理员/演示账号密码、采集器密钥）
docker compose up -d --build
docker compose ps                        # postgres/keycloak/kafka/redis/app 应 healthy，kafka-init 为 exited 0
curl -s localhost:8080/actuator/health   # {"status":"UP"}
```

打开：

| 地址 | 说明 |
|---|---|
| http://localhost:8080 | SPA（静态资源已打进 jar，由 app 提供） |
| http://localhost:${KEYCLOAK_HOST_PORT:-8081} | Keycloak（master 管理员 `admin`，密码见 `.env` 的 `KEYCLOAK_ADMIN_PASSWORD`） |
| localhost:5432 | PostgreSQL（`triagedeck/triagedeck`） |
| localhost:19092 | Kafka 对外监听（容器内为 `kafka:9092`） |

> 以上端口在 compose 里都只绑定 `127.0.0.1`（ADR-0030），局域网/公网不可达；
> 需要远程访问时用 SSH 隧道，不要把绑定改成 `0.0.0.0`（服务器的 `deploy-server.sh` 会直接拒绝）。

> Keycloak 默认发布在宿主机 `8081`。若该端口已被占用（远程容器 / VS Code 端口转发很常见），
> compose 会把容器 8081 转发到你本机的其它端口（例如 `8082`），此时访问 `http://localhost:8081`
> 会拿到浏览器级错误（无状态码、无错误体）。处理方式：
> 在 `.env` 里设 `KEYCLOAK_HOST_PORT=8082`，把 `KEYCLOAK_ISSUER_URI` 改成
> `http://localhost:8082/realms/triagedeck`，并在 `frontend/.env` 里把 `VITE_KEYCLOAK_URL`
> 也设为 `http://localhost:8082`，然后 `docker compose up -d keycloak app` 重建。
> `KC_HOSTNAME` 与 app 的 `KEYCLOAK_ISSUER_URI` 默认跟随 `KEYCLOAK_HOST_PORT`（设 8082 就一起变 8082）；
> 换域名/公网地址时才需要设 `KEYCLOAK_PUBLIC_URL`。realm 已内置 `8082` 的 redirectUris。
>
> 服务器上用 `compose.server.yml`（GitHub CD 与手工运维都只用它），两个文件的分工与命令见
> [docs/ops/cd-deployment.md](./docs/ops/cd-deployment.md) §0。
>
> 服务器公网入口是 **`https://app.kevivian.com`**：nginx 终结 TLS，`/` 转 app（8080），
> `/realms/` `/resources/` 转 Keycloak（8081），因此 OIDC issuer 与前端同源。
> `/admin/`（Keycloak 管理后台）**默认不开放**：需先在服务器创建 htpasswd 并用
> `install-reverse-proxy.sh --admin-basic-auth` 安装，否则 nginx 直接 `deny all`（ADR-0030）。
> `.env` 的 `KEYCLOAK_PUBLIC_URL` 必须等于这个域名。
>
> **`https://kevivian.com`** 是官网首页（同一镜像里的 `/landing/index.html` 与 `/assets/`），
> 点击 Login 跳到 `https://app.kevivian.com` 由现有 OIDC 接管；`www` 301 到根域。
> 两个域名的配置与安装脚本见 [docs/ops/reverse-proxy.md](./docs/ops/reverse-proxy.md)。

首次启动时：Flyway 自动建表；`kafka-init` 显式创建 4 个 topic；Keycloak 导入 `keycloak/realm-export.json`，其中演示密码与客户端密钥使用 `${KC_...}` 占位符，由 Keycloak 容器环境变量解析。

Keycloak 使用 **PostgreSQL 独立库 `keycloak`**（`KC_DB=postgres`，`KC_DB_URL=jdbc:postgresql://postgres:5432/keycloak`），不再使用 dev 模式内嵌 H2；
该库由 `./scripts/start-stack.sh` 幂等创建，也可手工执行：

```bash
docker compose exec postgres psql -U triagedeck -d postgres -c "CREATE DATABASE keycloak OWNER triagedeck"
```

> 也可以用交互式脚本：`./scripts/start-stack.sh`（可选只启动部分服务、是否重建 app）。
>
> - 选「仅 app」时会**自动补齐** `postgres / kafka / keycloak`；选「仅 keycloak」会自动补齐 `postgres`（keycloak 现在依赖 postgres 库）；若 kafka 是本次新启动的，还会自动跑一次 `kafka-init` 建 topic。
> - 启动 keycloak 前脚本会确保 `keycloak` 库存在（不存在则 `CREATE DATABASE`），新机器/清库后无需手工建库。
> - `docker compose up --wait` 失败时，脚本会列出未运行/不健康容器的 `state / exit / oom / health` 与最近 20 行日志，并给出常见原因（Docker 内存不足导致 kafka 被 OOMKill 时 `oom=true`、`exit=137`）。
> - 五容器同时运行建议：**Docker Desktop ≥6GB**；**macOS 本机 Colima 4GB（保守 3GB）、CPU 2**（该机器总共 8GB 内存）。
>   不到 4GB 时脚本会先打 `WARN`，并同时给出两种运行时的扩容命令：
>   - Colima：`colima stop && colima start --memory 4 --cpu 2`（改 `~/.colima/default/colima.yaml` 的 `memory`/`cpu` 后 `colima restart` 可持久化）
>   - Docker Desktop：Settings → Resources → Memory ≥6GB（调大后 Apply & Restart）
> - 内存不够时最典型的现象：`kafka` 被 OOMKill（`ExitCode 137`、`oom=true`），随后 app 报
>   `No resolvable bootstrap urls in bootstrap.servers`（不是配置错，是对端容器没起来）。
> - Colima 若 `ARCH=x86_64`（Apple Silicon 上靠 binfmt 模拟），容器内 JVM 编译会非常慢；
>   可接受重建容器的话，用 `colima delete && colima start --arch aarch64 --memory 4 --cpu 2` 会快很多（镜像需重新拉取）。
> - 旧版本用的 dev 模式内嵌 H2 **已弃用**（现为 PostgreSQL `keycloak` 库）。从旧配置升级时，旧的 H2 数据在容器可写层，
>   执行 `docker compose rm -sf keycloak && docker compose up -d keycloak` 重建即可（realm 会由 `--import-realm` 重新导入）。

### 5.2 本地开发（依赖用容器，后端/前端跑宿主机）

```bash
./scripts/start-stack.sh            # 选择 postgres / kafka / keycloak
./scripts/create-kafka-topics.sh    # 宿主机 Kafka 场景显式建 4 个 topic
set -a; source .env; set +a         # 本地 bootRun 读 DB_PASSWORD 等变量（.env 不自动加载）
./gradlew :app:bootRun              # 后端 :8080
./scripts/start-frontend.sh         # Vite :5173（首次自动 npm ci）
```

- Vite 已配置 `/api` → `http://localhost:8080` 代理。
- 前端默认 Keycloak 地址 `http://localhost:8081`，可用 `VITE_KEYCLOAK_URL` 覆盖。
- 后端跑宿主机时 `KC_ADMIN_BASE_URL` 保持默认 `http://localhost:8081` 即可。

#### 本地前端连接服务器后端调试

```bash
cd frontend
npm run dev:server                  # 控制台：http://localhost:5173（对应 app.kevivian.com）
npm run dev:learn                   # 学习中心：http://localhost:5174（对应 learn.kevivian.com）
```

- 设置 `VITE_DEV_BACKEND` 后，Vite 把 `/api` 与 `/runtime-config.js` 代理到服务器，OIDC 地址使用服务器下发值。
- 控制台入口 `localhost:5173` 对应 `app.kevivian.com`，登录跳转服务器 Keycloak 后回到 `http://localhost:5173/callback`。
- 学习中心入口 `localhost:5174` 根路径对应 `learn.kevivian.com`，登录回到 `http://localhost:5174/callback`；两个端口可同时运行。
- 本地端口需为 `5173` 或 `5174`（服务器 `triagedeck-spa` 客户端只放行这两个端口的 `/callback`）。
- 注意：写操作会真实写入线上数据；游客账号仅只读，调试写功能需用真实账号登录。不设置 `VITE_DEV_BACKEND` 时仍连接本机 `localhost:8080`。

#### Codespaces / 远程容器访问

前后端在 Codespace 里、浏览器在本机时，有三个东西必须同时成立，否则会出现「页面不停刷新 + Keycloak 请求失败」：

1. **只用 `http://localhost:5173` 访问，不要混用 `127.0.0.1`。**
   Keycloak 固定在 `http://localhost:${KEYCLOAK_HOST_PORT:-8081}`（compose 里 `KC_HOSTNAME`），JWT 的 `iss` 也是这个值；
   浏览器换成 `127.0.0.1` 会变成跨 site，cookie 与 issuer 都对不上，后端直接 401。
   若本机 8081 已被占用导致 VS Code 把该端口转发成 8082，按上一节的 `KEYCLOAK_HOST_PORT` 流程统一改到 8082。
2. **5173 / 8080 / 8081 三个端口都要转发。**
   `.devcontainer/devcontainer.json` 已声明 `forwardPorts`（VS Code「PORTS」面板应能看到三个端口）。
   命令行等价操作：
   ```bash
   gh codespace ports forward 5173:5173 8080:8080 8081:8081
   ```
   只转发 5173 时，浏览器请求 `localhost:8081/realms/...` 会连接失败，DevTools 里该请求的 Status 为空。
3. **不要用 `https://<codespace>-5173.app.github.dev` / `-8081.app.github.dev` 直接登录。**
   这类域名既没有登记进 realm 的 `redirectUris`，也会让 `iss` 变成该域名；后端只认 `localhost`。

> 前端用 `vite.config.ts`（`server.host: true` + `allowedHosts: true`）是为了让转发 Host 不被 Vite 403。
> 若确实要用 `*.app.github.dev` 打开 Vite 页面，还要给 `server.hmr` 指定 `clientPort: 443`，否则 HMR 客户端会反复整页重载。

### 5.3 静态演示模式（无需后端）

```bash
cd frontend
VITE_MOCK_MODE=true npm run dev     # http://localhost:5173
VITE_MOCK_MODE=true npm run build   # 产物 frontend/dist，可部署到任意静态托管
```

模拟模式下跳过 Keycloak，用内置数据渲染列表与看板，清除按钮禁用。

## 6. 配置项

| 变量 | 默认值 | 作用 |
|---|---|---|
| `DB_URL` | `jdbc:postgresql://localhost:5432/triagedeck` | 数据库地址 |
| `POSTGRES_PASSWORD` | 必填（示例 `change-me-db`） | Postgres 口令；app 的 `DB_PASSWORD` 复用它 |
| `DB_USERNAME` | `triagedeck` | 数据库账号 |
| `KAFKA_BOOTSTRAP_SERVERS` | `localhost:9092` | Kafka（容器内用 `kafka:9092`） |
| `KEYCLOAK_ISSUER_URI` | `http://localhost:8081/realms/triagedeck` | JWT issuer 校验（须与浏览器看到的 Keycloak 地址一致） |
| `KEYCLOAK_HOST_PORT` | `8081` | Keycloak 对外（宿主机）端口；`KC_HOSTNAME` 与 app 的 `KEYCLOAK_ISSUER_URI` 跟着它变 |
| `KEYCLOAK_JWK_SET_URI` | 同上 + `/protocol/openid-connect/certs` | JWKS（容器内用 `keycloak:8080`） |
| `KC_ADMIN_BASE_URL` | `http://localhost:8081` | 审计采集器访问 Keycloak Admin API（**容器内必须是 `http://keycloak:8080`**） |
| `KC_COLLECTOR_SECRET` | 必填（示例 `change-me-collector`） | 采集器客户端密钥；同时作为 realm 导入占位符 `${KC_COLLECTOR_SECRET}` |
| `KEYCLOAK_ADMIN_PASSWORD` | 必填（示例 `change-me-kc-admin`） | Keycloak master 管理员密码 |
| `KC_DEMO_ADMIN_PASSWORD` / `KC_DEMO_OPERATOR_PASSWORD` / `KC_DEMO_VIEWER_PASSWORD` | 必填（示例 `change-me-*`） | 三个演示账号密码，realm 导入时解析 |
| `KEYCLOAK_CLIENT_SECRET` | 空 | `ingest-service` 客户端密钥，仅 `generate_alerts.sh` 使用 |
| `AI_BASE_URL` | 空 | OpenAI 兼容网关地址，如 `https://api.openai.com/v1` |
| `AI_API_KEY` | 空 | 网关 API Key |
| `AI_MODEL` | `gpt-4o-mini` | 模型名 |
| `APP_AI_MOCK` | `false` | 置 `true` 走规则/模板，不调用外部 LLM |
| `VITE_KEYCLOAK_URL` | `http://localhost:8081` | 前端 OIDC authority |
| `VITE_DEV_BACKEND` | 未设置 | 设置后本地 Vite 代理 `/api` 与 `/runtime-config.js` 到该后端（如 `https://app.kevivian.com`） |
| `VITE_DEV_LEARN_ROOT` | 未设置 | `true` 时本地 Vite 根路径服务学习中心（`dev:learn`，端口 5174） |
| `VITE_MOCK_MODE` | 未设置 | `true` 启用静态演示模式 |

> 未配置 `AI_BASE_URL` / `AI_API_KEY` 时，AI 查询与简报自动回退到关键词规则，不会报错。

## 7. 演示账号与权限

| 账号 | 密码 | 角色 | 权限（Casbin） |
|---|---|---|---|
| `admin` | `KC_DEMO_ADMIN_PASSWORD` | admin | alert read/clear/ingest、audit read/export、ai briefing/query、whoami |
| `operator` | `KC_DEMO_OPERATOR_PASSWORD` | operator | alert read/clear、audit read、ai briefing/query、whoami |
| `viewer` | `KC_DEMO_VIEWER_PASSWORD` | viewer | alert read、audit read、ai briefing/query、whoami |

> 密码取自 `.env`（`cp .env.example .env` 后示例值为 `change-me-admin` / `change-me-operator` / `change-me-viewer`）。

- `ingest-service`（confidential client，`service` 角色）用于 `alert:ingest`。
- `triagedeck-audit-collector`（confidential client + 服务账号）用于读取 Keycloak 事件，角色 `realm-management: view-events / view-realm`。
- 无权限操作会被拒绝，并写入 `ACCESS_DENIED` 审计。

## 8. API 一览

所有接口都需要 `Authorization: Bearer <access_token>`；错误统一返回 `{"code","message","traceId"}`；时间入参出参均为 ISO-8601 UTC。

| 方法 | 路径 | 权限对象 | 说明 |
|---|---|---|---|
| GET | `/api/whoami` | `whoami:read` | 当前用户、角色、Casbin 权限 |
| GET | `/api/alerts/active` | `alert:read` | 活动告警分页（severity/source/keyword/时间筛选） |
| GET | `/api/alerts/history` | `alert:read` | 历史告警分页 |
| GET | `/api/alerts/{id}` | `alert:read` | 告警详情（最新载荷、合并字段、事件、清除状态） |
| POST | `/api/alerts/{id}/clear` | `alert:clear` | 幂等清除 |
| POST | `/api/alerts/ingest` | `alert:ingest` | 上报告警（REST 入口） |
| GET | `/api/audit/events` | `audit:read` | 审计查询（from/to/actor/action/outcome/page/size） |
| GET | `/api/audit/events/export` | `audit:export` | CSV 导出（`format=csv`，超限 422） |
| POST | `/api/ai/query` | `ai:query` | 自然语言查询 |
| POST | `/api/ai/briefing/{id}` | `ai:briefing` | 告警简报，SSE（`event: delta` / `event: done`） |
| GET | `/api/_perm/check` | `_perm:check` | 权限自检；仅 `app.security.test-endpoints=true` 时注册 |

机器可读契约：`docs/api/openapi.yaml`；前端类型由 `openapi-typescript` 生成。

## 9. 审计采集（登录 / 登出）

审计有两个来源，都写入 `audit_event`：

1. **APP**：`@Auditable` 切面对 service 方法记录 `ALERT_INGESTED` / `ALERT_CLEARED` / `ACCESS_DENIED` 等；
2. **KEYCLOAK**：`KeycloakEventCollector` 每 15 秒拉取 Realm Events。

采集要点：

- token：`POST /realms/triagedeck/protocol/openid-connect/token`（`client_credentials`）；
- 事件：`GET /admin/realms/triagedeck/events?dateFrom=&first=&max=`（Bearer）；
- 映射：`LOGIN → LOGIN/SUCCESS`、`LOGOUT → LOGOUT/SUCCESS`、`LOGIN_ERROR → LOGIN_FAILED/FAILED`；
- **Keycloak 26 的事件表示没有 `id` 字段**，因此 `source_event_id` 由 `kc:{type}:{time}:{sessionId|userId|ip}` 生成；
- 写库统一走 `AuditWriter`，`audit_event.source_event_id` 上有部分唯一索引，重复采集不会重复入库；
- 游标表 `keycloak_cursor(id='realm-events')`；`dateFrom` 回退 1 天做重叠，`time < 游标` 的旧事件跳过；
- `LOGOUT` 事件不含 `username`，用同页 `LOGIN` 的 `userId → username` 映射解析（无需额外授 `view-users`）；
- `keycloak/realm-export.json` 不保存任何明文口令：用 `${KC_DEMO_*}` / `${KC_COLLECTOR_SECRET}` 占位符，由 Keycloak 容器环境变量在导入时解析。

自查 SQL：

```bash
docker compose exec postgres psql -U triagedeck -c \
  "select action,outcome,actor,source,occurred_at from audit_event order by occurred_at desc limit 10;"
```

关键日志：

```bash
docker compose logs app | grep -E 'keycloak_collect|keycloak_insert_failed'
# 正常：action=keycloak_collect processed=1 lastEventTime=...
```

## 10. 常用命令

```bash
# 编译 + 单测
./gradlew build
./gradlew :alert:test
./gradlew :audit:test

# 前端
cd frontend && npm run typecheck && npm run build

# OpenAPI → TS 类型（生成物需提交）
cd frontend && npx openapi-typescript ../docs/api/openapi.yaml -o src/shared/api/schema.d.ts

# 容器
docker compose ps
docker compose logs -f app
docker compose down            # 不要加 -v，保留 PostgreSQL 数据

# Kafka 造数
./scripts/create-kafka-topics.sh
./scripts/send-kafka-alerts.sh                          # 交互式
./scripts/send-kafka-alerts.sh --count=10 --severity=MIXED --type=threshold -y
./scripts/send-kafka-alerts.sh --doctor                 # 只体检链路，不发消息

# 设备模拟器
./gradlew :device-simulator:run --args="--count=10 --mode=kafka"
./gradlew :device-simulator:run --args="--count=10 --mode=kafka --bootstrap=localhost:19092"
```

## 11. 常见问题

| 现象 | 原因 / 处理 |
|---|---|
| 登录后接口 401 | token 过期或 issuer 不匹配；确认 `KEYCLOAK_ISSUER_URI` 与浏览器访问的 Keycloak 地址一致 |
| 采集器 `401 invalid_client` | realm 里没有 `triagedeck-audit-collector`，或 secret 不一致；重建 Keycloak 或在线补客户端与角色 |
| 采集器 `Connection refused` | `KC_ADMIN_BASE_URL` 错：**容器内是 `http://keycloak:8080`**，宿主机是 `http://localhost:8081` |
| 采集器 `events_disabled` | realm 未启用 events；确认导入的是最新 `keycloak/realm-export.json` |
| 刚重建 Keycloak 后登录报用户名/密码错误 | `.env` 里 `KC_DEMO_*` 未设置或与实际输入不一致；改完 `.env` 需 `docker compose up -d --force-recreate keycloak` 重新导入 |
| `docker compose` 报 `POSTGRES_PASSWORD is required` | `.env` 缺少必填变量；按 `.env.example` 补齐 |
| `audit_event` 没有登录记录 | 同上；另外 Keycloak 只在真实登录/登出动作时产生事件 |
| 改了 `realm-export.json` 不生效 | Keycloak 无数据卷，`--import-realm` 只在**创建容器**时导入：`docker compose up -d --force-recreate keycloak` |
| 前端 404（本地直接跑 jar） | 前端产物不再入库：用 `cd frontend && npm run dev`（:5173）或 `docker compose up -d --build app` 由 Dockerfile 构建 |
| 前端请求 404 | 开发时用 `:5173`（带 `/api` 代理），不要直接用静态服务器打开 |
| 简报 SSE 失败 | 必须 POST + `Accept: text/event-stream`（前端已用 fetch 流解析，不要用 EventSource） |

## 12. 合并前检查清单

```bash
# 1) 后端编译 + 单测
./gradlew build

# 0) 确认 .env 已按 .env.example 填好必填变量（DB / Keycloak / 采集器）
docker compose config -q

# 2) 前端类型检查 + 构建
cd frontend && npm run typecheck && npm run build

# 3) 回到仓库根，全栈重建（Dockerfile 会构建前端并打进 jar）+ 健康检查
cd ..
docker compose up -d --build
curl -s localhost:8080/actuator/health
```

冒烟剧本（约 8 分钟）：

1. 用 `admin` 登录（密码取 `.env` 的 `KC_DEMO_ADMIN_PASSWORD`），`whoami` 显示角色与权限；
2. 活动告警有数据（没有就 `./scripts/send-kafka-alerts.sh --count=5 -y`）；
3. 点开详情：字段、事件、最新载荷正常；
4. 清除一条：活动列表减少、历史列表出现；
5. 审计时间线出现 `ALERT_CLEARED`；退出/重新登录后 ≤15s 出现 `LOGIN` / `LOGOUT`；
6. 用 `viewer` 登录（密码取 `.env` 的 `KC_DEMO_VIEWER_PASSWORD`）后清除按钮不可用；直接调清除接口返回 403 且审计出现 `ACCESS_DENIED`；
7. AI 查询「最近一小时的高危告警」有结果；详情页简报能流式输出（未配 LLM 时走规则回退）。

## 13. 已知限制

- `AlertReadPort` 只读 `alerts_active`：AI 自然语言查询与简报目前仅覆盖**活动告警**，历史范围不支持。
- AI 查询与告警上报视图的样式仍以基础布局为主（部分类名尚无样式定义）。
- Keycloak 无持久化卷：重建容器会重置 realm（演示账号随导出文件恢复，手工改动会丢失）。
- 前端产物不再入库（ADR-0032 §7）：`./gradlew :app:bootRun` 或直接 `java -jar` 不带界面，本地看页面请用 `cd frontend && npm run dev`（:5173，代理 `/api`）或 `docker compose up -d --build app`。

## 14. 文档索引

| 你想知道 | 读这个 |
|---|---|
| 项目结构、链路图、配置与排障地图 | `docs/architecture-overview.md` |
| 需求原文（US 编号） | `docs/01-requirements.md` |
| 本期范围与需求勘误 | `docs/03-scope-v1.md` |
| 总体设计与端点地图 | `docs/02-design.md` |
| 字段/枚举/错误码/表结构/接口（唯一真相） | `docs/02b-contract.md` |
| 各模块实现细节 | `docs/lld/01-auth.md` … `docs/lld/05-platform-notify.md` |
| 接口契约（机器可读） | `docs/api/openapi.yaml` |
| 数据库 ER / 索引 | `docs/db/schema-v1.md` |
| 任务与验收 | `docs/ai-tasks.md` |
| 决策记录 | `docs/adr/`（0001…0032） |
| 需求追溯 | `docs/traceability.md` |
| 每个任务的实施记录 | `docs/ai-log/Txx.md` |

总入口 `docs/00-index.md`；硬约束 `AGENTS.md`。

## 15. 二期

见 `docs/03-scope-v1.md §3`（自动清除、审计哈希链、交接摘要等）。



