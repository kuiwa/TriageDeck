# ADR-0031 安全配置默认值加固：DB 密码（生产必填）、健康端点分环境、演示口令单一来源

- 状态：已修订（部分采纳；§1 改为「生产必填」，其余由 ADR-0032 实施）
- 日期：2026-12-09（2026-12-09 修订）
- 影响：`app/src/main/resources/application.yaml`、`docker-compose.yml`、`.env.example`
- 依赖：ADR-0020（默认配置在仓库、覆盖在服务器）、ADR-0030（Keycloak 公网 443 处置）

## 背景

在任务 28（项目质量整理）的调研中，发现三处与安全/配置直接相关的问题，均属“配置项可直达生产但默认值不安全”的范畴：

1. **数据库密码可为空**：`application.yaml` 中 `spring.datasource.password: ${DB_PASSWORD:}`，默认空字符串。若通过 `./gradlew :app:bootRun` 启动且宿主机未加载 `.env`，PostgreSQL 将以无密码或弱口令运行；对本地开发而言是攻击面，对误配置部署而言是数据泄露风险。
2. **健康端点在生产环境也暴露详情**：`management.endpoint.health.show-details: always`，对任何人（包括未认证的扫描器）都返回数据库、磁盘等内部状态，违反“最小暴露面”原则。
3. **演示口令硬编码重复**：`KC_DEMO_GUEST_PASSWORD: change-me-guest` 在 `docker-compose.yml` 中出现 3 次（129、169、297 行），且 297 行的 `GUEST_PASSWORD` 又带独立默认值。三处值若不一致，游客登录会静默失败，且“改一处忘改另一处”易导致生产口令泄露到示例文件。

以上问题均未在现有 ADR 中覆盖，且修改都属“配置改动，不新增依赖、不改 DDL、不跨模块”，适合合并在一份 ADR 里统一决策。

## 决策

### 1. `DB_PASSWORD` 维持本地空默认，生产由 compose 强制（2026-12-09 修订）

> 原方案是全局必填（`${DB_PASSWORD:?...}`）。评审后改为「生产必填」，理由见 ADR-0032 §决策 1：
> `./gradlew :app:bootRun` 是文档承诺的本地启动方式，全局必填会让它直接失败，违背 ADR-0020
> 「默认配置必须能独立工作」；而生产侧已由 `docker-compose.yml` 的
> `DB_PASSWORD: ${POSTGRES_PASSWORD:?…}`（`compose.server.yml` include 了它）强制。
>
> 因此 `application.yaml` 的 `spring.datasource.password` 保持 `${DB_PASSWORD:}`，
> 但必须补注释说明「空默认仅适用于本机直连 bootRun」。

- `.env.example` 仍保留示例值 `change-me-db`，并在文件头部给出生产使用警告。

### 2. 健康端点详情按环境区分（已由 ADR-0032 实施）

- 本地开发（默认 / `.env` 未设置时）：`show-details: always`，保持调试便利。
- 生产环境：由 `compose.server.yml` 通过 `MANAGEMENT_ENDPOINT_HEALTH_SHOW_DETAILS=never` 覆盖，仅返回 `{"status":"UP"}`。
- 实现方式：`application.yaml` 中 `management.endpoint.health.show-details: ${MANAGEMENT_ENDPOINT_HEALTH_SHOW_DETAILS:always}`，服务器覆盖为 `never`。

### 3. 演示口令单一来源，消除三处重复（已由 ADR-0032 实施）

> 实施方式改为 YAML 锚点 `x-guest-password: &guest-password ${KC_DEMO_GUEST_PASSWORD:-change-me-guest}`，
> 三处引用同一锚点；`application.yaml` 的 `app.guest.password` 默认改为空（fail-closed）。

- `KC_DEMO_GUEST_PASSWORD` 只在 `docker-compose.yml` 顶部定义一次（锚点），供 keycloak / keycloak-init / app 共用。
- `keycloak-init` 与 app 的 `GUEST_PASSWORD` 均引用同一锚点，不再各自写 `:-change-me-guest` 默认值。
- 未设置时沿用示例默认口令，但 app 侧未拿到 `GUEST_PASSWORD` 时游客入口隐藏。

### 4. `.env.example` 增加生产使用警告

在文件头部增加注释块，说明：
- 仅供本地开发参考；
- 所有 `change-me-*` 均需替换；
- 生产环境建议 `GUEST_ENABLED=false` 或替换强随机密码。

## 契约/代码改动清单（2026-12-09 修订后）

| 文件 | 改动 | 状态 |
|---|---|---|
| `app/src/main/resources/application.yaml` | `spring.datasource.password` **保持** `${DB_PASSWORD:}` 并补注释；`management.endpoint.health.show-details` 改为 `${MANAGEMENT_ENDPOINT_HEALTH_SHOW_DETAILS:always}`；`app.guest.password` 默认改为空 | 已实施（ADR-0032） |
| `docker-compose.yml` | 新增 `x-guest-password` 锚点并被 keycloak / keycloak-init / app 三处引用；app 新增 `MANAGEMENT_ENDPOINT_HEALTH_SHOW_DETAILS: ${MANAGEMENT_ENDPOINT_HEALTH_SHOW_DETAILS:-always}` | 已实施（ADR-0032） |
| `compose.server.yml` | app 新增 `MANAGEMENT_ENDPOINT_HEALTH_SHOW_DETAILS: never`（生产环境覆盖） | 已实施（ADR-0032） |
| `.env.example` | 头部生产使用警告；补充健康端点详情与游客口令来源说明 | 已实施（ADR-0032） |

接口契约、DDL、前端类型、错误码均无改动；不涉及跨模块 import，不新增依赖，不在 Controller 写业务逻辑，符合 AGENTS.md 硬约束。

## 测试计划

1. `./gradlew :app:bootRun` 在未设 `DB_PASSWORD` 时仍以空密码启动（本地约定），连接 compose 的 Postgres 时由数据库拒绝——这是本地行为，生产由 compose 的 `POSTGRES_PASSWORD:?` 拦截。
2. `docker compose -f docker-compose.yml config -q` 与 `docker compose -f compose.server.yml config -q` 均通过（本机无 Docker daemon 时改为部署前人工步骤）。
3. 本地 `curl -s localhost:8080/actuator/health` 返回包含详情（`always`）；服务器侧 `never` 后只返回 `{"status":"UP"}`。
4. `./gradlew test --offline` 通过（两个 `@SpringBootTest` 已排除 `DataSourceAutoConfiguration`）。
5. 未配置 `GUEST_PASSWORD` 时 `/runtime-config.js` 不含 `guest` 字段。

## 替代方案

- **`DB_PASSWORD` 全局必填（本 ADR 原方案）**：会破坏文档承诺的本地 `bootRun`，且生产强制点已由 compose 覆盖；改为生产必填（ADR-0032 §决策 1）。
- **生产环境健康端点完全关闭**：运维排障失去重要信号，且 Actuator 默认已对外不暴露敏感端点，`never` 足够，拒绝完全关闭。
- **`KC_DEMO_GUEST_PASSWORD` 保留三处独立默认**：属重复配置，易漂移，拒绝（改用 YAML 锚点）。
- **不改 `.env.example`，只改代码**：示例文件的 `change-me-*` 直接复制到生产的风险未消除，拒绝。

## 后果

- 正面：生产健康端点不再泄漏内部状态；演示口令只有一处真值来源；本地 `bootRun` 仍可用；无 compose 环境时游客入口默认关闭。
- 负面：服务器部署需确认 `compose.server.yml` 已覆盖健康端点详情级别；本地直连 bootRun 若忘记 `DB_PASSWORD` 会得到数据库拒绝而不是清晰的启动期提示。
- 回滚：将 `application.yaml` 两处改回原值，并恢复 `docker-compose.yml` 三处独立默认值，即可回到之前行为；无数据迁移，无契约影响。

## 提交记录

- 实施方：ADR-0032（`docs/adr/0032-project-quality-cleanup-and-config-hardening.md`）
- commit-id：见 ADR-0032「提交记录」
- 提交信息：`T-OPS-10(repo): 项目质量整理与配置加固 [ai-generated]`
