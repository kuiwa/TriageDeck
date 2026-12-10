# TriageDeck 架构总览

> 目的：一页看懂「这个项目由什么组成、数据怎么流动、配置在哪里、出问题先看哪里」。
> 面向新同学、评审人和对外讲解。字段级契约以 [`02b-contract.md`](./02b-contract.md) 为准，
> 决策背景见 [`docs/adr/`](./adr/)，本文只做结构化串讲，不复制字段定义。

## 1. 一句话定位

TriageDeck 是**告警分诊台 + 统一审计**的控制台：外部告警（HTTP / Kafka / Redis）进来后被规范化、按指纹合并、
分诊展示，清除动作和越权访问全部落审计；AI 只能读和生成文本，不能改状态。

| 层 | 选型 | 说明 |
|---|---|---|
| 后端 | Java 21 + Spring Boot 3.5 | 模块化单体，虚拟线程开启，单进程 |
| 前端 | React 19 + TypeScript + Vite + TanStack Query | 手写 CSS；控制台与官网两个 Vite 入口 |
| 认证 | Keycloak 26（OIDC + PKCE） | 浏览器拿 JWT，后端做资源服务器校验 |
| 授权 | Casbin（jcasbin） | `@RequirePermission` + 拦截器，不设网关 |
| 存储 | PostgreSQL 16 + Flyway | 8 张表，迁移脚本在 `app/src/main/resources/db/migration/` |
| 消息 | Kafka 3.8 单节点 KRaft | 6 个 topic（含 DLT），入口可切 Redis |
| 缓存 | Redis 7 | 活动告警读缓存（默认关闭）、Redis 摄入模式 |
| AI | OpenAI 兼容 Chat Completions | 失败回退关键词规则；只读告警 |

## 2. 运行拓扑

```mermaid
graph LR
  subgraph Browser["浏览器"]
    SPA["控制台 SPA<br/>index.html"]
    Landing["官网首页<br/>landing/index.html"]
  end

  subgraph Edge["宿主机 nginx（443 终止 TLS）"]
    N1["app.kevivian.com<br/>/  /realms/  /resources/  /admin/"]
    N2["kevivian.com<br/>只放行 / /assets /favicon"]
    N3["IP 入口<br/>301 到域名 / SNI 拒绝"]
  end

  subgraph Stack["docker compose 单机栈"]
    APP["app :8080<br/>Spring Boot + SPA"]
    KC["keycloak :8081"]
    PG[("postgres :5432")]
    KF[("kafka :9092 / 19092")]
    RD[("redis :6379")]
  end

  SPA --> N1
  Landing --> N2
  N1 --> APP
  N1 --> KC
  APP --> PG
  APP --> KF
  APP --> RD
  KC --> PG
```

要点：

- 浏览器只经 nginx 访问；`app` 与 `keycloak` 只绑回环，基础设施端口不对外（ADR-0024 / ADR-0030）。
- issuer 必须等于浏览器地址栏的 origin，否则「登录成功但接口 401 循环」。
- 官网在根域，只开白名单路径；控制台在 `app.` 子域，`/realms/`、`/resources/`、`/admin/` 反代给 Keycloak。

## 3. 模块与依赖

```mermaid
graph TD
  app["app<br/>启动 / 配置 / Flyway / 错误 envelope"]
  security["security<br/>JWT 转换 / Casbin / runtime-config"]
  alert["alert<br/>摄入·合并·列表·清除·天气"]
  audit["audit<br/>审计写入 / Keycloak 采集 / 查询导出"]
  ai["ai<br/>自然语言查询 / 简报 SSE"]
  notify["notify<br/>alert.cleared → notification"]
  site["site<br/>官网访问计数 / 留言板"]
  platform["platform<br/>注解 / 事件 / Kafka 错误 / ApiError / TraceIds"]

  app --> security
  app --> alert
  app --> audit
  app --> ai
  app --> notify
  app --> site
  alert --> platform
  alert --> security
  audit --> platform
  audit --> security
  ai --> alert
  ai --> platform
  ai --> security
  notify --> platform
  site --> platform
  site --> security
```

| 模块 | 职责 | 关键类 |
|---|---|---|
| `platform` | 横切能力，不依赖业务 | `@Auditable`、`@RequirePermission`、`DomainEventBus`、`KafkaErrorHandlingConfig`、`ProcessedEventStore`、`ApiError`、`TraceIds` |
| `security` | 认证与授权 | `SecurityConfig`、`JwtRoleConverter`、`PermissionInterceptor`、`RuntimeConfigController` |
| `alert` | 告警主域 + 天气采集 | `AlertIngestService`、`AlertClearService`、`AlertReadPortImpl`、`WeatherCollector`、`WeatherRuleService` |
| `audit` | 审计写入与查询 | `AuditableAuditAdvice`、`AuditWriterImpl`、`KeycloakEventCollector`、`AuditMaskingService` |
| `ai` | 只读 AI 能力 | `AiQueryService`、`AiBriefingService`、`AiGateway` |
| `notify` | 清除事件落通知 | `NotificationConsumerService` |
| `site` | 官网访问计数与留言板 | `SiteVisitService`、`GuestbookService` |
| `app` | 装配 | `TriageDeckApplication`、`ApiErrorController`、`SpaWebConfig` |

边界规则由每个模块的 `*ArchitectureTest`（ArchUnit）强制：不允许 import 其它模块的 Repository；
跨模块只能走领域事件、`@Auditable`、显式只读接口（例如 `alert/api/port/AlertReadPort`）。

## 4. 数据模型

```mermaid
erDiagram
  ALERTS_ACTIVE ||--o{ ALERT_EVENT : "每次摄入追加事件"
  ALERTS_HISTORY ||--o{ NOTIFICATION : "清除后写通知"

  ALERTS_ACTIVE {
    uuid id PK
    char fingerprint UK
    text severity
    timestamptz last_seen_at
    int occurrence_count
    jsonb latest_payload
  }
  ALERTS_HISTORY {
    uuid id PK
    char fingerprint
    timestamptz cleared_at
    text cleared_by
  }
  ALERT_EVENT {
    uuid id PK
    uuid alert_id
    timestamptz occurred_at
    text ingress
  }
  AUDIT_EVENT {
    uuid id PK
    text action
    text outcome
    text actor
    text trace_id
    jsonb detail
  }
  PROCESSED_EVENT {
    text consumer_group PK
    text topic PK
    int partition_no PK
    bigint record_offset PK
  }
  KEYCLOAK_CURSOR {
    text id PK
    bigint last_event_time
  }
  NOTIFICATION {
    uuid id PK
    uuid alert_id
    text channel
  }
  WEATHER_OBSERVATION {
    uuid id PK
    text collection_id UK
    text location_key
    timestamptz observed_at
  }
```

- `alerts_active.fingerprint` 唯一：摄入一律 `insert ... on conflict (fingerprint) do update`，不做「先查再插」（ADR-0003）。
- 清除 = 同一事务内一条 SQL：`insert into alerts_history … on conflict do nothing` 后 `delete from alerts_active`；提交成功才发 `alert.cleared`（ADR-0002）。0 行移动表示已清除或不存在。
- `processed_event` 是 Kafka 消费幂等台账，主键为 `(consumer_group, topic, partition_no, record_offset)`，与业务表无外键。
- `weather_observation` 是天气采集快照（V2 迁移），`collection_id` 唯一用于逻辑幂等；告警由规则引擎再生成，两者无外键。

## 5. 核心链路

### 5.1 告警摄入（三个入口，一个服务）

```mermaid
flowchart LR
  H["HTTP<br/>POST /api/alerts/ingest"] --> S["AlertIngestService"]
  K["Kafka<br/>alert.ingested"] --> C1["AlertKafkaConsumerService"]
  R["Redis<br/>BLPOP alert:ingested"] --> C2["RedisIngressChannel"]
  C1 --> S
  C2 --> S
  S --> U["upsert alerts_active<br/>on conflict fingerprint"]
  U --> E["append alert_event"]
  U --> I["AlertCacheInvalidationEvent"]
  S --> D["解析失败 → .dlt"]
```

- 入口模式由 `APP_ALERT_INGRESS_MODE=kafka|redis` 切换，同一个镜像。
- Kafka 消费失败走 `DefaultErrorHandler` 重试，超限进 `*.dlt`；Redis 模式用 `dedupe-ttl` 去重。

### 5.2 清除与通知

```mermaid
sequenceDiagram
  participant U as 用户（operator/admin）
  participant A as app
  participant DB as PostgreSQL
  participant K as Kafka
  participant N as notify

  U->>A: POST /api/alerts/{id}/clear
  A->>A: Casbin 校验 alert:clear
  A->>DB: 同一事务：insert 历史（on conflict do nothing）+ delete 活动
  A->>K: 提交后发 alert.cleared
  A->>DB: 审计 ALERT_CLEARED（事务外层，REQUIRES_NEW）
  A-->>U: 200 / 409 ALREADY_CLEARED
  K->>N: 消费 alert.cleared
  N->>DB: processed_event 幂等 + notification
```

### 5.3 认证与授权

```mermaid
sequenceDiagram
  participant B as 浏览器
  participant KC as Keycloak
  participant A as app

  B->>A: GET /runtime-config.js（公开）
  A-->>B: keycloakUrl / homeUrl / guest?
  B->>KC: 授权码 + PKCE(S256)
  KC-->>B: code
  B->>A: GET /callback（转发 index.html）
  B->>KC: code 换 token
  KC-->>B: access_token（realm_access.roles）
  B->>A: /api/** + Bearer token
  A->>A: JwtRoleConverter → ROLE_*
  A->>A: PermissionInterceptor → Casbin(obj, act)
  A-->>B: 200 / 403（写 ACCESS_DENIED 审计）
```

- 角色只有四个：`admin` / `operator` / `viewer` / `service`，权限矩阵在 `security/src/main/resources/casbin/policy.csv`。
- 任何 Controller 方法没有 `@RequirePermission` 都会被拦截器拒绝（fail-closed）。
- token 只放内存（`InMemoryWebStorage`），`apiFetch` 每次请求现取、401 时静默续期并重试一次。

### 5.4 审计

```mermaid
flowchart LR
  M["@Auditable 方法"] --> ASP["AuditableAuditAdvice<br/>最高优先级 Advisor"]
  ASP --> W["AuditWriter<br/>REQUIRES_NEW"]
  W --> T[("audit_event")]
  D["403 AccessDeniedHandler"] --> W
  KCE["KeycloakEventCollector<br/>每 15s"] --> T
  Q["GET /api/audit/events"] --> MASK["AuditMaskingService<br/>按角色脱敏"]
  Q2["GET /api/audit/export"] --> CSV["CSV（受同一权限）"]
```

- 审计 advice 调到事务最外层：业务回滚时不会误记 `SUCCESS`。
- Keycloak 的 LOGIN / LOGOUT / LOGIN_ERROR 由定时采集器补进审计（游标表 `keycloak_cursor`）。
- IP 与详情按角色脱敏，`admin` 可用 `audit:read_raw`。

### 5.5 AI

```mermaid
flowchart LR
  Q["POST /api/ai/query"] --> M1["LLM 解析问题 → 过滤条件"]
  M1 --> F["AlertReadPort<br/>只读活动告警"]
  Q -.失败.-> KWR["关键词规则回退"]
  B["POST /api/ai/briefing/{id}<br/>Accept: text/event-stream"] --> M2["AiBriefingService"]
  M2 --> F
  M2 --> SSE["delta / done 事件流"]
```

AI 模块只依赖 `AlertReadPort`（只读接口），不 import alert 的 Repository，也不调用任何写服务（ADR-0009）。

### 5.6 天气 → 告警

```mermaid
flowchart LR
  P["@Scheduled<br/>poll-interval 300s"] --> C["WeatherCollector"]
  C --> OM["Open-Meteo API"]
  OM --> T1["weather.observation"]
  T1 --> WC["WeatherKafkaConsumerService"]
  WC --> RULE["WeatherRuleService<br/>v2 门限 + 城市覆盖"]
  RULE --> ING["AlertIngestService"]
  ING --> ACT[("alerts_active")]
  EXP["WeatherAlertExpiryService<br/>按业务时区日切"] --> ACT
```

- 门限文档默认值在 `alert/src/main/resources/weather-alert-rules.json`，运行时经 `PUT /api/weather/rules` 热更新并落盘。
- 城市注册表落盘到 `app.weather.registry-file`；删除城市只停止后续采集，已有告警按日过期策略清理。
- 这是「告警模块通用性」的示范：换成股票等定时数据源，只需要新的采集器 + 门限规则。

## 6. 前端结构

```text
frontend/src
├── auth/           oidc-client-ts（PKCE、内存 token、静默续期、游客登录）
├── features/
│   ├── alerts/     components / hooks / 天气配置
│   ├── audit/      时间线、筛选、CSV 导出
│   └── ai/         自然语言查询、简报流
├── landing/        官网首页（独立 Vite 入口，无登录依赖）
└── shared/         apiFetch/apiClient、i18n、表格与通用组件
```

- 取数统一走 TanStack Query；不在 `useEffect` 里 fetch，不手写 axios。
- 搜索与排序在前端完成（ADR-0022），不因此调用后端。
- `window.__TD_CONFIG__` 由后端 `/runtime-config.js` 注入（Keycloak 地址、首页地址、游客凭据），
  换端口/域名不需要重建前端。

## 7. 配置层次（ADR-0020 / ADR-0032）

```mermaid
flowchart TD
  R["仓库默认<br/>application.yaml / 内置 JSON"] --> C["compose 环境变量<br/>.env + docker-compose.yml"]
  C --> S["服务器覆盖<br/>compose.server.yml"]
  S --> F["服务器专属目录<br/>/opt/triagedeck/weather、/opt/triagedeck/casbin"]
```

| 变量 | 作用 | 默认 |
|---|---|---|
| `DB_URL` / `DB_USERNAME` / `DB_PASSWORD` | PostgreSQL | `localhost:5432`，密码空（仅本机 bootRun） |
| `KAFKA_BOOTSTRAP_SERVERS` | Kafka 地址 | `localhost:9092` |
| `KEYCLOAK_ISSUER_URI` / `KEYCLOAK_JWK_SET_URI` | JWT 校验 | 本机 `localhost:8081` |
| `KC_COLLECTOR_SECRET` | 审计采集器 client secret | 必填（compose） |
| `APP_ALERT_INGRESS_MODE` | `kafka` / `redis` | `kafka` |
| `APP_ALERT_CACHE_ENABLED` | 活动告警 Redis 缓存 | `false` |
| `CASBIN_POLICY_DIR` | 外置策略目录 | 空（用 classpath） |
| `WEATHER_ENABLED` / `WEATHER_RULES_FILE` / `WEATHER_REGISTRY_FILE` | 天气采集 | 关闭 / classpath / 文件 |
| `MANAGEMENT_ENDPOINT_HEALTH_SHOW_DETAILS` | 健康端点详情 | 本地 `always`，服务器 `never` |
| `GUEST_ENABLED` / `GUEST_PASSWORD` | 官网游客只读入口 | 开启 / compose 锚点注入 |

原则：仓库只放能独立工作的默认值；服务器已有配置一律不覆盖；服务器专属文件放独立目录，不进仓库。

## 8. 部署形态

```mermaid
flowchart LR
  DEV["本地<br/>docker compose up -d --build"] --> STACK1["app 本地构建"]
  PR["push main"] --> CI["CI：gradle test + compose config + 前端构建"]
  CI --> CD["CD：构建镜像 → GHCR"]
  CD --> SRV["服务器<br/>compose.server.yml 拉镜像"]
  SRV --> STACK2["app / keycloak / postgres / kafka / redis"]
```

| 场景 | 入口 | 说明 |
|---|---|---|
| 本地全栈 | `docker compose up -d --build` | 五服务 + `kafka-init` 建 topic |
| 本地只跑后端 | `./gradlew :app:bootRun` | 依赖仍由 compose 提供；无前端页面 |
| 本地前端 | `cd frontend && npm run dev` | :5173，`/api` 代理到 :8080 |
| 服务器 | `docker compose -f compose.server.yml up -d` | 镜像来自 GHCR，`restart: unless-stopped`，基础设施不发布宿主端口 |

## 9. 排障地图

| 现象 | 先看 |
|---|---|
| 登录后 401 循环 | `KEYCLOAK_ISSUER_URI` 是否等于浏览器 origin；nginx 是否传了 `X-Forwarded-*` |
| 403 但角色看着对 | `policy.csv` 是否有该 `obj/act`；`audit_event` 里应有 `ACCESS_DENIED` |
| 告警列表不更新 | 摄入模式与 topic；`alert.ingested.dlt` 是否有消息 |
| 清除后历史没有 | 同一事务是否回滚；`alert_event` 是否有清除事件 |
| 审计缺登录记录 | realm 是否启用 events；采集器 secret 是否正确 |
| 天气没告警 | `WEATHER_ENABLED`、城市坐标、门限文件是否被覆盖 |
| 健康端点只有 status | 服务器 `MANAGEMENT_ENDPOINT_HEALTH_SHOW_DETAILS=never`（预期行为） |

## 10. 已知边界

- 单节点：Kafka、PostgreSQL、Keycloak 都是单实例，没有高可用。
- 天气观测的 `collection-retention-days` 裁剪尚未实现（契约 §0.6 保留该键）。
- 集成测试以单测 + ArchUnit 为主，Testcontainers `IT` 基建待补。
- AI 只覆盖活动告警（`AlertReadPort` 只读 `alerts_active`）。
- nginx 安全响应头、realm 暴力破解保护尚未启用（见 ADR-0032 §后果）。

## 11. 三分钟讲解脚本

1. **问题**：告警多源、噪声大、处置过程要可追溯 → 需要一个分诊台 + 统一审计。
2. **结构**：单进程模块化单体，7 个 Gradle 模块；前端打进同一个 jar；依赖只有 PG / Kafka / Redis / Keycloak。
3. **主链路**：三入口摄入 → 指纹合并 → 分诊 → 清除；清除与越权都落审计；AI 只读。
4. **安全**：Keycloak PKCE 拿 JWT，Casbin 按 `obj/act` 授权，后端 fail-closed 拦截；公网只开 nginx 443。
5. **可扩展**：天气是「定时数据源 + 门限规则」的样板，换数据源只写采集器 + 规则。

需要继续展开的地方：字段与错误码看 `02b-contract.md`，模块实现细节看 `docs/lld/`，
决策原因看 `docs/adr/`，部署与运维看 `docs/ops/`。
