# ADR-0032 项目质量整理：配置加固、冗余清理与文档对齐

- 状态：已实施
- 日期：2026-12-09
- 影响：`app/src/main/resources/application.yaml`、`docker-compose.yml`、`compose.server.yml`、`.env.example`、
  `keycloak/realm-export.json`、`keycloak/triagedeck-spa-client.patch.json`、`frontend/src/shared/api/apiClient.ts`（及调用点）、
  `Dockerfile`、`app/src/main/resources/static/**`（移除）、`README.md`、`AGENTS.md`、`docs/00-index.md`、`docs/plan-implementation.md`、`docs/02-design.md`
- 依赖：ADR-0014（前端构建进 CI）、ADR-0020（默认配置在仓库、覆盖在服务器）、ADR-0024（域名为主入口）、ADR-0030（Keycloak 公网 443 处置）、ADR-0031（安全配置默认值加固）

## 背景

任务 28「项目整理」对仓库做了一次全量检查（后端 7 个模块、前端、nginx、Keycloak、CI/CD、compose、文档），
确认的问题分为三类：可直达生产的默认值、长期堆积的冗余文件、与代码不一致的文档描述。

ADR-0031 提出的三条安全默认值问题中，健康端点详情、游客口令重复两项在本轮落地；
DB 密码必填一项按用户决策改为「生产必填」而不是全局必填（原因见「决策 1」）。
其余问题（nginx 安全响应头、Keycloak 暴力破解、CI 在 PR 构建前端等）不在本轮范围，作为建议记录在 §后果。

## 决策

### 1. `DB_PASSWORD` 维持本地空默认，生产由 compose 强制

`./gradlew :app:bootRun` 是仓库文档承诺的本地启动方式（见 `docker-compose.yml` 头注释），
若把 `spring.datasource.password` 改成 `${DB_PASSWORD:?...}`，本地未导出该变量时直接启动失败，
违背 ADR-0020「默认配置必须能独立工作」。

生产侧的强制点已经存在：`docker-compose.yml` 的 app 服务声明
`DB_PASSWORD: ${POSTGRES_PASSWORD:?...}`，而 `compose.server.yml` include 了它。
因此生产漏配 `POSTGRES_PASSWORD` 时 compose 直接拒绝启动，不会以空密码跑起来。

`application.yaml` 中该行保留空默认并补注释，说明「空默认只适用于本机直连 bootRun」。

### 2. 健康端点详情按环境区分

- 默认（本地）：`management.endpoint.health.show-details: ${MANAGEMENT_ENDPOINT_HEALTH_SHOW_DETAILS:always}`，保留调试便利。
- 服务器：`compose.server.yml` 覆盖为 `never`，匿名请求只得到 `{"status":"UP"}`。
- `docker-compose.yml` 透传该变量，便于本地按需关闭。
- `compose` 的 healthcheck 使用 `curl -f`，与详情级别无关，不受影响。

### 3. 游客口令单一真值

`docker-compose.yml` 顶部增加扩展字段锚点：

```yaml
x-guest-password: &guest-password ${KC_DEMO_GUEST_PASSWORD:-change-me-guest}
```

keycloak、keycloak-init、app 三处引用同一锚点，删除各自独立的 `:-change-me-guest` 默认值。
`application.yaml` 的 `app.guest.password` 改为 `${GUEST_PASSWORD:}`：
compose 环境下由锚点注入；直接 bootRun 且未配置时为空，`RuntimeConfigController` 的 `guestAvailable()`
返回 false，游客入口隐藏（fail-closed）。

### 4. 删除 Keycloak 里已废弃的 IP 白名单

ADR-0024 之后，IP 入口只做 301 到域名，`http://1.15.146.245/callback`、
`http://1.15.146.245:8080/callback` 及其 webOrigins、post-logout 白名单永远不会再被使用，
留在模板里只会扩大 redirect_uri 白名单。`realm-export.json` 与 `triagedeck-spa-client.patch.json` 同步删除。
已存在的 realm 由 `keycloak-init` 的 patch 覆盖，下一次同步即生效。

### 5. 删除未消费的配置键

以下键在仓库中无任何读取点，属于「配了但不生效」，从 `application.yaml` 删除：

| 键 | 现状 |
|---|---|
| `app.ai.sse-timeout` | 无读取点 |
| `app.ai.max-concurrent-briefings` | 无读取点 |
| `app.weather.request-timeout` | `OpenMeteoAdapter` 使用硬编码 5s/10s |
| `app.weather.max-retries` | 无读取点 |
| `app.weather.collection-retention-days` | 无裁剪任务 |

`WeatherProperties` 的字段与契约 `02b-contract.md §0.6` 的条目保留，作为后续实现的默认值来源；
实现时按契约重新暴露为可配置项即可。

### 6. 前端 `apiClient` 去掉未使用的 `accessToken` 形参

token 已由 `apiFetch` 在每次请求时通过 `ensureFreshToken()` 现取，并在 401 时静默续期重试。
`apiClient.ts` 各函数的 `accessToken` 形参从未被使用，调用方却在传组件里的旧 token，容易误导后人。
删除形参并同步 5 处调用点。

### 7. 仓库瘦身

| 删除项 | 理由 |
|---|---|
| `settings.gradle` | 与 `settings.gradle.kts` 并存；实测 Groovy 版生效（rootProject 名为 `TriageDeck`），`.kts` 是死文件 |
| `gen_script.py` | 一次性生成 `generate_alerts.sh` 的脚本，无引用 |
| `generate_alerts_back.sh` | `generate_alerts.sh` 的旧备份，无引用 |
| `M4_VERIFICATION_STATUS.md` | 2026-11-25 的阶段性验收，内容已被后续部署文档取代 |
| `cline-constraints.md` | `AGENTS.md` 的重复副本，且已漂移（Tailwind、BizException 等与代码不符） |
| `idle/` | 空目录残留 |
| `app/src/main/resources/static/**` | 已入库的前端构建产物，与源码易漂移；Docker 构建由 Dockerfile 重新生成 |

删除 `static/**` 后，本地查看界面有两种方式：`cd frontend && npm run dev`（5173，代理 `/api`），
或 `docker compose up -d --build app`。README 已同步说明。

### 8. 文档对齐

- `README.md`：分支状态、五容器（含 redis）、ArchUnit 边界测试已存在、静态产物不再入库及对应的本地运行方式、故障排查行。
- `AGENTS.md`：前端技术栈（React 19 + TS + Vite + TanStack Query，无 Tailwind/shadcn/zod）、业务异常实际形态、容器数与命令。
- `docs/00-index.md`：ADR 索引范围更新到 0032。
- `docs/02-design.md`、`docs/plan-implementation.md`：Tailwind 与「构建产物拷进 static」的旧描述。

## 契约/代码改动清单

| 文件 | 改动 |
|---|---|
| `app/src/main/resources/application.yaml` | 健康端点详情改为环境变量；guest 密码默认空；删除 5 个未消费键 |
| `docker-compose.yml` | 增加 `x-guest-password` 锚点并被三处引用；app 透传 `MANAGEMENT_ENDPOINT_HEALTH_SHOW_DETAILS` |
| `compose.server.yml` | app 覆盖 `MANAGEMENT_ENDPOINT_HEALTH_SHOW_DETAILS: never` |
| `.env.example` | 补健康端点详情与游客口令来源说明 |
| `keycloak/realm-export.json`、`keycloak/triagedeck-spa-client.patch.json` | 删除 IP 回调/来源/登出白名单 |
| `frontend/src/shared/api/apiClient.ts` 及 5 处调用点 | 删除未使用的 `accessToken` 形参 |
| `Dockerfile` | COPY 行去掉 `settings.gradle` |
| `settings.gradle`、`gen_script.py`、`generate_alerts_back.sh`、`M4_VERIFICATION_STATUS.md`、`cline-constraints.md`、`app/src/main/resources/static/**` | 删除 |
| `README.md`、`AGENTS.md`、`docs/00-index.md`、`docs/02-design.md`、`docs/plan-implementation.md` | 文档对齐 |

接口契约、DDL、错误码、Casbin 策略均无改动；不新增依赖、不跨模块 import、不在 Controller 写业务逻辑。

## 测试计划

1. `./gradlew test --offline`：单元测试与各模块 ArchUnit 边界测试通过；两个 `@SpringBootTest` 已排除 `DataSourceAutoConfiguration`，不受 `DB_PASSWORD` 空默认影响。
2. `cd frontend && npm run typecheck && npm run build`：删除形参后类型收敛、构建通过。
3. YAML 结构：用 Python 自定义 tag 构造器解析 `docker-compose.yml` / `compose.server.yml`，确认锚点与 `!override`/`!reset` 结构合法（本机 Docker daemon 不可用，`docker compose config -q` 作为部署前人工步骤）。
4. grep 断言：`apiClient.ts` 无 `accessToken` 形参；Keycloak 两个 JSON 无 `1.15.146.245`；`application.yaml` 无 5 个死键；`show-details` 不再是裸值。
5. 运行时抽查（人工）：`curl -s localhost:8080/actuator/health` 本地返回详情；服务器 `never` 后只返回 `{"status":"UP"}`；`/runtime-config.js` 在未配置 `GUEST_PASSWORD` 时不含 `guest` 字段。

## 替代方案

- **`DB_PASSWORD` 全局必填（ADR-0031 原方案）**：更严格，但会破坏文档承诺的本地 `bootRun`，且生产强制点已由 compose 覆盖，收益不足，拒绝。
- **保留 `static/**` 并增加 CI 一致性校验**：需要额外构建步骤比对 hash，成本高于收益，且 Docker 构建本就会重新生成，拒绝。
- **保留 `settings.gradle` 只改 `rootProject.name`**：两份 settings 文件仍会让读者误判生效版本，拒绝。
- **删除 `WeatherProperties` 的死字段**：这些字段同时是契约 §0.6 的默认值来源，删除后实现时必须重写，保留。
- **本轮一并加 nginx 安全响应头 / Keycloak 暴力破解 / CI PR 前端构建**：均属独立变更面，混在一个提交里难以回滚，拆分为后续任务。

## 后果

- 正面：生产健康端点不再泄漏内部状态；游客口令只有一处真值；已废弃 IP 白名单清除；默认配置与实际生效行为一致；仓库不再存放易漂移的构建产物与重复文档。
- 负面：本地 `bootRun` 不再直接带界面（需 `npm run dev` 或 compose 构建）；`settings.gradle` 删除后 rootProject 名从 `TriageDeck` 变为 `triagedeck`（仅影响报告与产物前缀）；无 compose 环境时游客入口默认关闭。
- 未处理（建议后续单独任务）：nginx 基础安全响应头与根域 HSTS、`triagedeck` realm 暴力破解保护、CI 在 PR 构建前端、app 容器非 root 运行、`ApiErrorController` 的 409/422 领域语义、`TraceIds` 与 `X-Trace-Id` 的关联、天气观测保留策略实现、Testcontainers 集成测试基线。
- 回滚：`git revert` 单个提交即可；无数据迁移，无契约破坏。

## 提交记录

- commit-id：`266114d`
- 提交信息：`T-OPS-10(repo): 项目质量整理与配置加固 [ai-generated]`
