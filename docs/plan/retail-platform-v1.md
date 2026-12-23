# 家具全渠道销售及库存协同平台：一期实施计划（方案 A）

> 状态：计划待确认（R0 文档阶段，尚未修改业务代码）
> 创建：2026-12-22
> 依据：`.local/MinerU_markdown_家具全渠道销售及库存协同平台功能方案_2135242535054979072.md`、2026-12-22 方案讨论
> 决策：方案 A（现有单体新增 `:retail` 业务域）+ 一期垂直闭环；前端使用独立子域 `https://retail.kevivian.com`
> **定位：个人学习模块**（仅本人演示与学习 ERP 核心业务，不对其他用户开放、不承载生产业务）。因此不要求高可用、压测与容量规划，资源开销按单人低负载评估（见 §2.7）。
> 进度记录：在本文「§9 实施进度」逐项勾选并补日期 / 提交号 / ADR 编号。

---

## 1. 目标、范围与约束

### 1.1 一期目标

用一套可运行、可演示、可测试的垂直闭环，深入实践 ERP 核心业务：

```
模拟渠道订单接入
  → 平台 SKU 映射到 ERP SKU
  → 可用库存判断
  → 锁库
  → 工厂仓生成出库任务
  → 拣货 / 复核 / 发货
  → 配送 / 安装 / 签收
  → 模拟 ERP 幂等回传
  → 总部基础看板
```

重点学习并落地：

- 单据流与状态机：销售订单、出库单、配送安装单。
- 库存账本：余额表 + 只增流水，所有库存变化可追溯。
- 锁库 / 释放 / 核销：并发下不超卖，不出现负可用量。
- 数据隔离：经销商只能看到本店订单、库存与流水；总部看全局。
- 外部系统集成：渠道订单幂等接入、ERP 回执幂等、outbox / inbox 与重试。
- 模块化单体边界：`retail` 不依赖其他业务模块内部实现。

### 1.2 一期范围（必做）

| 模块 | 一期内容 |
|---|---|
| 平台与网店 | 维护平台、网店、授权状态、负责人；按店铺查询订单 |
| 商品中心 | 模拟 ERP 商品同步；平台 SKU → ERP SKU 映射；未映射拒绝履约 |
| 库存中心 | 工厂仓 / 经销商店面节点；现有量、锁定量、可用量；入库、出库、盘点调整；只增流水 |
| 订单中心 | 模拟渠道订单接入（幂等）；审核、取消；库存分配；状态回传 |
| 履约中心 | 生成出库任务；拣货、复核、发货；配送、预约、安装、签收 |
| 经销商 | 独立账号；仅本店库存、流水、订单查询；受限操作 |
| ERP 集成 | 模拟 ERP 商品接口；订单/出库/履约结果回传；幂等收件箱；失败重试 |
| 总部看板 | 订单数、待发货、库存总量/可用量、缺货/超时提示（基础聚合） |
| 独立子域 | `https://retail.kevivian.com` 页面与 `/api/retail/` 接口 |

### 1.3 一期明确不做（二期清单）

- 真实京东 / 天猫 / 抖音 API 对接与真实 ERP 字段对接。
- 复杂拆单 / 合单、自动分仓优化、经销商店自动发货分配。
- 补货申请审批、跨店 / 仓店调拨在途、盘点差异审批流。
- 完整售后退换 / 维修 / 补件流程、复杂对账与经营分析 BI。
- 培训、权限审批流、消息通知、多语言（沿用现有中文为主）。

### 1.4 硬约束

- 遵守 `AGENTS.md`：不跨模块 import、Controller 不写业务逻辑、不先 select 再 insert、事务只在 service public 方法、`@Auditable` 关键操作、前端禁止 `any`、日志不打敏感数据。
- 不新增未授权依赖；现有依赖不足时必须先停下来申请。
- 新增 DDL 前必须先写契约与 ADR，并经用户确认表结构后才能写 Flyway 迁移。
- 不修改现有告警、审计、学习中心、官网的行为与测试断言；新增内容只做增量。
- 不直接把零售表和页面塞进 `alert` 模块。
- 状态迁移、库存扣减、幂等写入必须由数据库约束或单语句保证，禁止 Java 端 `synchronized` / 应用锁。

---

## 2. 架构与模块边界

### 2.1 后端模块

```text
app → platform, security, alert, audit, ai, notify, site, learn, retail
retail → platform, security
```

- 新增 Gradle 模块 `:retail`，包根 `com.triagedeck.retail`。
- 一期保持单个 `:retail` 模块，模块内按业务分包：

```text
com.triagedeck.retail
├── api              Controller、DTO(record)、异常处理
├── config           零售配置、数据范围解析、模拟适配器装配
├── integration      渠道 / ERP 端口与模拟实现
├── catalog          商品、SKU 映射
├── inventory        库存余额、流水、锁库
├── order            销售订单、订单行、状态机
├── fulfillment      出库、配送、安装
├── master           经销商、仓库/门店、网店、用户范围
└── report           总部看板聚合
```

- 模块内包依赖方向：`api → service → domain/repo`；`integration` 由 `service` 通过端口调用；`report` 只读各领域查询接口或只读视图。
- `retail` 只依赖 `platform`、`security`，禁止依赖 `alert`、`audit`、`ai`、`learn`、`site`、`notify`。
- 外部系统用端口 + 模拟适配器：
  - `ChannelOrderPort`：渠道订单接入模型。
  - `ErpGatewayPort`：ERP 商品同步与结果回传。
  - 一期实现 `MockChannelOrderAdapter`、`MockErpGatewayAdapter`，不新增依赖。

### 2.2 前端入口与子域

- Vite 增加第四个入口：`frontend/retail/index.html` + `frontend/src/retail/*`。
- 生产地址：`https://retail.kevivian.com/`。
- 生产 OIDC 回调：`https://retail.kevivian.com/retail/callback`。
- 本地开发：`npm run dev:retail`，端口 `5175`，回调 `http://localhost:5175/callback`。
- 复用现有 Keycloak 客户端 `triagedeck-spa`；access token 只放内存（`oidc-client-ts` + `InMemoryWebStorage`），禁止放 `localStorage` / `sessionStorage`。
- 复用 `frontend/src/shared` 的 `apiFetch`、错误描述、i18n、主题与表格工具；不手写新的 axios / fetch 封装。
- 前端类型由 `docs/api/openapi.yaml` 经 `openapi-typescript` 生成，不手写接口类型。

### 2.3 子域 nginx 暴露范围

`deploy/nginx/triagedeck-retail.conf` 仅放行：

| 路径 | 目标 | 说明 |
|---|---|---|
| `/` | `127.0.0.1:8080/retail/index.html` | 零售 SPA 首页 |
| `/assets/` | `127.0.0.1:8080` | 共用的 Vite 产物 |
| `/retail/` | `127.0.0.1:8080` | 零售静态资源 / 回调转发 |
| `/runtime-config.js` | `127.0.0.1:8080` | Keycloak 地址与运行期配置 |
| `/api/retail/` | `127.0.0.1:8080` | 仅零售接口，仍需 Bearer |
| `/favicon.ico` | `127.0.0.1:8080` | 图标 |

其余路径一律 404，不暴露 `/api/alerts`、`/api/audit`、`/api/learn`、`/admin` 等。

### 2.4 技术栈（全部沿用仓库现状，不新增依赖）

| 层 | 选型 | 在本项目中的落点 / 约束 |
|---|---|---|
| 语言与运行时 | Java 21 + Spring Boot 3.5.x（虚拟线程已开） | 与现有模块一致；版本以 `gradle/libs.versions.toml` 为准 |
| 构建 | Gradle 多模块（Kotlin DSL） | 新增 `:retail`，`settings.gradle.kts`、`app/build.gradle.kts`、`Dockerfile` 同步 |
| Web / 校验 | Spring MVC、Bean Validation、Actuator | DTO 用 `record`；错误统一 `ApiError(code,message,traceId)` |
| 持久化 | Spring Data JPA（实体 CRUD）+ `NamedParameterJdbcTemplate`（条件更新、聚合、流水查询） | 条件扣减/释放、看板聚合、幂等 upsert 用 SQL 单语句或 `insert ... on conflict`，禁止先查后改 |
| 数据库与迁移 | PostgreSQL 16 + Flyway | SQL 唯一副本在 `app/src/main/resources/db/migration/`，`V26+` 编号确认后定稿 |
| 消息 | spring-kafka（Boot 自动配置） | 复用现有 broker；新增 `retail.channel.orders` 主题，消费侧用 `ProcessedEventStore` 幂等；不手写 `KafkaTemplate` bean |
| 缓存 | Redis（现有） | 一期不强制使用；仅看板如需缓存再按 ADR 接入，不引入新组件 |
| 认证 | Keycloak OIDC + PKCE（`oidc-client-ts`、resource server JWT） | 复用 `triagedeck-spa`，token 只在内存；新增角色走 realm-export + 同步脚本 |
| 授权 | jCasbin `policy.csv` + `@RequirePermission` | 动作权限走 Casbin；数据范围（经销商/节点）走应用内 `retail_user_scope` |
| 审计 | `@Auditable` + 审计 AOP（已有） | 零售关键动作只加注解与 `TargetType` 增量，不自建审计表 |
| 定时任务 | Spring `@Scheduled` | ERP outbox 重试投递、超时订单扫描；不引入调度中间件 |
| 状态机 | 手写枚举 + 合法迁移表 + 单点 guard | 不引入状态机库；非法迁移抛契约错误 |
| 文档 | springdoc + `docs/api/openapi.yaml` | 前端类型由 `openapi-typescript` 生成，不手写 |
| 前端 | React 19 + TypeScript + Vite + TanStack Query | 独立子域入口；手写 CSS，沿用 `shared/theme.css`；不引入 UI 框架/图表库，看板用 CSS 卡片 + 内联 SVG |
| 测试 | JUnit 5 + AssertJ + Mockito + MockMvc、Testcontainers（postgres / kafka / keycloak）、ArchUnit | 集成测试 `IT` 后缀；测试容器镜像需本机已有或可拉取，单测层不依赖容器 |
| 部署与 CI | Docker Compose、nginx 子域、现有 Gitee/GitHub 流水线 | 复用 `deploy/nginx`、`scripts/install-reverse-proxy.sh`、`local-pipeline-test` 门禁 |

新增运行期配置（默认在仓库、可被服务器覆盖，遵守 `AGENTS.md §10`，均落在 `application.yaml` 的 `app.retail.*`）：

```yaml
app:
  retail:
    site-url: https://retail.kevivian.com
    channel:
      mode: simulation   # simulation | http（未来真实渠道适配器）
    erp:
      mode: local        # local | http（未来真实 ERP 适配器）
    simulation:
      enabled: true      # 模拟入口总开关；无真实接口期间必须为 true
    outbox:
      retry-batch: 50
      max-retry: 5
```

### 2.5 现有项目复用地图

> 原则：行为相同的直接复用（导入/注入/照搬模式），不重写；零售业务表与页面不外溢到现有模块。

| 零售需要的能力 | 现有资产（路径） | 复用方式 |
|---|---|---|
| 模块骨架、依赖版本 | `settings.gradle.kts`、`build.gradle.kts`、各模块 `build.gradle.kts`、`gradle/libs.versions.toml`、`Dockerfile`、`scripts/check-dockerfile-modules.sh` | 照 `learn` 模块新增 `:retail`；Dockerfile 增加 `COPY retail` 并跑检查脚本 |
| 动作权限 | `platform/.../security/RequirePermission`、`security/.../config/PermissionInterceptor`、`security/.../auth/PermissionService`、`security/src/main/resources/casbin/policy.csv` | Controller 加 `@RequirePermission(obj="retail", act=...)`；仅在 `policy.csv` 追加角色-权限行 |
| 当前用户与角色 | `security/.../auth/CurrentActor`、`JwtRoleConverter`、`WhoamiController` | 服务层取当前用户 subject/角色作为操作人与范围解析输入 |
| 统一错误响应 | `platform/.../error/ApiError`、`platform/.../trace/TraceIds`、`app/.../config/ApiErrorController` | 零售 `@RestControllerAdvice` 返回同一 `ApiError`，可预期错误用 `ResponseStatusException` 或模块内异常 |
| 审计 | `platform/.../audit/Auditable`、`AuditTargetResolver`、`TargetType`、`audit/.../AuditableAuditAdvice`、`AuditWriter`、`AuditMaskingService` | 关键写操作加 `@Auditable`；`TargetType` 追加零售目标枚举，不改审计写入链路 |
| 幂等消息消费 | `platform/.../kafka/ProcessedEventStore`、`KafkaErrorHandlingConfig`、`alert/.../kafka/AlertIngestListener` | 渠道订单 Kafka 消费照此实现：先 `tryMark`，同事务写业务 |
| 事务后发事件 | `platform/.../event/DomainEventBus` | outbox / 领域事件在事务提交后发布，回滚不发 |
| 幂等入库 | `alert/.../service/AlertIngestService` 的 `insert ... on conflict do update` | 渠道订单/ERP 回执照此写法，不先查后插 |
| 多通道摄入与开关 | `platform/.../ingress/IngressChannel`、`alert/.../kafka/KafkaIngressChannel`、`RedisIngressChannel` | 渠道订单先做 HTTP + Kafka 两个入口，共用 `OrderIngestService` |
| 动态配置与默认/覆盖 | `alert/.../weather/WeatherConfigService` 及 ADR-0017/0020 | 分仓/补货规则、模拟开关等用同一"仓库默认 + 服务器覆盖"模式 |
| 模块内异常处理 | `alert/.../api/WeatherConfigExceptionHandler`、`AlertIngestExceptionHandler` | 照此写 `RetailExceptionHandler`，不集中到 app |
| 独立子域入口 | `frontend/src/learn/*`、`frontend/learn/index.html`、`frontend/vite.config.ts` 的 `learnRoot` 逻辑、`SpaWebConfig`、`security/.../api/RuntimeConfigController`、`deploy/nginx/triagedeck-learn.conf`、`scripts/install-reverse-proxy.sh` | 按 §6 复制 learn 同构：新增 `frontend/retail/*`、`triagedeck-retail.conf` 与 `--retail-domain` 参数；不改造 learn 本身 |
| 登录与 token | `frontend/src/learn/userManager.ts`、`frontend/src/auth/{runtimeConfig,accessToken,keycloakUrls}.ts` | 照 learn 写 `frontend/src/retail/userManager.ts`，`InMemoryWebStorage`，不落 storage |
| 前端请求与错误 | `frontend/src/shared/api/{apiFetch,apiClient,apiError}.ts`、`shared/api/schema.d.ts` | 直接复用 `apiFetch` + 统一错误描述；类型由 `openapi-typescript` 重新生成 |
| 表格排序/筛选/分页 | `frontend/src/shared/table/{useTableSort,filterRows}.ts`、`frontend/src/shared/components/{Modal,Pagination,SortableHeader}.tsx` | 订单/库存/流水列表复用，不重复写 |
| TanStack Query 写法 | `frontend/src/features/alerts/hooks/*`、`features/audit/hooks/*` | 照此写 `useRetailOrders` / `useInventory` 等，禁止 `useEffect` 里 fetch |
| 模拟录入表单 | `frontend/src/features/alerts/components/IngestForm.tsx` | 作为"模拟下单 / 模拟 ERP 同步"页面蓝本 |
| 演示数据与模拟工具 | `tools/device-simulator`、`scripts/send-kafka-alerts.sh`、`scripts/generate_alerts.sh` | 照此提供 `scripts/send-retail-orders.sh` 与种子脚本（见 §2.6） |
| Keycloak 用户与角色 | `keycloak/realm-export.json`、`keycloak/triagedeck-spa-client.patch.json`、`scripts/sync-keycloak-client.sh`、`docker-compose.yml` 的 `keycloak-init` | 增量追加零售角色/演示用户/回调地址，不改现有账号语义 |
| 健康检查与部署 | `docker-compose.yml`、`compose.server.yml`、`scripts/deploy-server.sh` | 只用现有 compose 服务，不新增中间件容器 |
| 测试基线与边界 | 各模块 `*ArchitectureTest`、`learn` 的集成测试写法、`local-pipeline-test` | 新增 `RetailArchitectureTest` 与服务/集成测试，沿用相同命名与断言风格 |

明确**不复用**：`alert`/`audit`/`learn` 的业务 Repository 与表（`audit` 只通过 `@Auditable` 注解间接写入）；`ai` 模块不参与零售；Retail 页面不复用告警表格组件，只复用 `shared` 通用件。

### 2.6 无外部接口时的模拟、测试与使用方案

现实前提：当前没有京东/天猫/抖音开放平台账号、没有 ERP 接口文档与沙箱。方案把"外部接口"收敛为两个端口，一期全部由**产品内置模拟适配器**实现，且模拟数据走与未来真实适配器完全相同的业务管道（映射、幂等、锁库、状态机、outbox、审计一个都不跳过）。

#### 2.6.1 端口与适配器

| 端口 | 一期实现（默认） | 未来真实实现（二期） | 切换方式 |
|---|---|---|---|
| `ChannelOrderPort`（拉单/接单） | `SimulationChannelAdapter`：HTTP 模拟入口 + Kafka 主题 `retail.channel.orders` | 平台开放平台适配器（OAuth、签名、增量拉单） | `app.retail.channel.mode` |
| `ErpGatewayPort`（商品同步、结果回传） | `LocalErpAdapter`：读写库内本地 ERP 镜像表 + 本地商品目录 | 企业 ERP HTTP 适配器 | `app.retail.erp.mode` |
| 配送/安装回执 | 前端人工推进（仓管/运营） | 承运商/送装服务商接口 | 二期同一端口扩展 |

为本地 ERP 镜像新增 2 张只被适配器访问的表（随 R1 契约确认）：`retail_local_erp_product`（ERP 商品目录种子）、`retail_local_erp_receipt`（收到的回传单据，用于人工核对"到底回了什么"）。业务模块不直接读写这两张表，保持端口隔离。

#### 2.6.2 内置模拟入口（页面 + 接口）

| 入口 | 权限 | 行为 |
|---|---|---|
| `POST /api/retail/sim/channel-orders`（页面「模拟下单」） | `retail:configure` | 入参：平台、店铺、外部订单号（可自动生成）、SKU 行、数量、收货区域。直接调用与真实入口相同的 `OrderIngestService`；可勾选"重复提交"验证幂等 |
| Kafka `retail.channel.orders` + `scripts/send-retail-orders.sh` | 服务端消费 | 验证异步链路与 `ProcessedEventStore`；脚本风格照 `scripts/send-kafka-alerts.sh` |
| `POST /api/retail/sim/erp/sync-products`（页面「ERP 商品同步」） | `retail:configure` | 读 `retail_local_erp_product`，经真实 `ProductSyncService` 写入 `retail_product` |
| `POST /api/retail/sim/erp/fail-next` `{count}`（页面「注入 ERP 投递失败」） | `retail:configure` | 仅内存计数器：让接下来 N 次 outbox 投递失败，用于演示 `RETRY` 与 `DEAD`，重启自动清零 |
| 页面「ERP 回传记录」 | `retail:read` | 展示 outbox 状态 + `retail_local_erp_receipt` 内容，回答"回传了什么" |
| 开关 `app.retail.simulation.enabled` | 配置 | 关闭后所有 `/api/retail/sim/**` 返回 404，真实适配器接入后可随时关闭 |

所有模拟写操作同样带 `@Auditable`，日志只打 `action/orderId/traceId`。

#### 2.6.3 演示数据与本地真实使用

- `scripts/seed-retail-demo.sh`（幂等，`docker compose exec postgres psql` 直连）：1 个工厂仓、2 个经销商（华东/华南）与 2 个店面、3 个网店（京东/天猫/抖音各 1）、5 个 ERP 商品、对应平台 SKU 映射、初始库存（如每 SKU 100）、1 条已禁用映射（用于验证未映射拒绝）。
- Keycloak：`realm-export.json` 与 `keycloak-init` 增量加入角色 `retail-operator` / `retail-warehouse` / `retail-dealer` 与演示账号；realm 开启 `registrationEmailAsUsername`，实际登录用户名/邮箱为 `retail-operator@triagedeck.local`、`retail-warehouse@triagedeck.local`、`dealer-a@triagedeck.local`、`dealer-b@triagedeck.local`，口令 `KC_DEMO_RETAIL_PASSWORD`（默认 `change-me-retail`）；演示账号移除 `default-roles-triagedeck`（避免继承 `learner`）。`retail_user_scope` 由种子脚本按账号绑定：`dealer-a` 只绑华东店、`dealer-b` 只绑华南店、`retail-warehouse` 绑工厂仓。真实登录、真实 JWT、真实 Casbin，不需要任何外部身份系统。
- 本地启动：`docker compose up -d postgres keycloak kafka redis` → 后端启动 → `cd frontend && npm run dev:retail`（5175）→ 浏览器访问，全流程不访问外网。
- 一个普通用户（验收人）不被要求会 curl：浏览器内完成"模拟下单 → 审核 → 仓库发货 → 配送安装 → 签收 → 看 ERP 回传记录 → 看总部看板"。

#### 2.6.4 分层测试手段（CI 与本地均不依赖外部接口）

1. **单元/切片**：状态机迁移表（合法/非法逐对断言）、映射校验、数据范围解析、模拟适配器本身。`ChannelOrderPort` / `ErpGatewayPort` 在 service 测试中可替换为测试桩，业务代码不感知。
2. **集成测试（Testcontainers PostgreSQL，不降级到 H2）**：
   - 并发锁库：多线程抢同一余额，断言 `available >= 0` 且成功数等于可用量；
   - 账本不变量：任意操作序列后 `on_hand = sum(qty_delta)`；
   - 幂等：重复 HTTP 推送 / 重复 Kafka 同偏移、同 `(source, idempotency_key)` 重放只生效一次；
   - outbox：注入失败后进入 `RETRY`、超过阈值 `DEAD`、恢复后不重复写业务/流水；
   - 数据隔离：MockMvc 带不同角色 JWT，经销商 A 读不到 B 的节点/订单/流水；越权返回契约错误；
   - 前端：`npm run typecheck && npm run build` 与关键组件纯函数测试（不新增 e2e 依赖，Playwright 仍按 AGENTS 暂不引入）。
3. **脚本化冒烟（实现 R6 后补）**：给定种子数据后，按 §2.6.5 步骤用少量 curl/HTTP 调用复现，作为发布前人工或本地检查清单。
4. **现有测试回归**：不修改 alert/audit/learn/site 断言；推送前跑 `local-pipeline-test`。

#### 2.6.5 验收走查剧本（一期"能用"的定义）

| # | 操作人 | 操作 | 预期可观察结果 |
|---|---|---|---|
| 1 | 总部管理员 | 登录零售子域，查看主数据与商品映射 | 看到 1 仓 2 店 3 网店 5 商品；模拟同步 ERP 商品成功 |
| 2 | 电商运营 | 模拟下单：京东店 2 件 | 新订单 `PENDING_REVIEW`，订单来源/店铺保留 |
| 3 | 电商运营 | 勾选"重复提交"同一外部订单号 | 仍只有 1 单，不重复锁库，返回已存在 |
| 4 | 电商运营 | 对一个未映射 SKU 模拟下单并审核 | 被拒绝并提示 `RETAIL_SKU_UNMAPPED`，不产生锁库 |
| 5 | 电商运营 | 审核通过 | 订单 `ALLOCATED`；库存 `reserved += 2`、`available -= 2`；流水新增 `RESERVE` |
| 6 | 工厂仓人员 | 生成并推进出库任务：拣货→复核→发货 | 出库单 `SHIPPED`；`CONSUME` 流水、`on_hand -= 2`、`reserved -= 2`；订单 `FULFILLING` |
| 7 | 工厂仓人员 | 取消已发货订单（尝试） | 被拒绝，返回 `RETAIL_INVALID_STATE_TRANSITION`，数据不变 |
| 8 | 运营/仓管 | 配送预约→配送→安装→签收 | 订单 `COMPLETED`；outbox 记录 `SENT`，ERP 回传记录表可见签收内容 |
| 9 | 管理员 | 页面注入 ERP 投递失败后触发新回传 | 记录先 `RETRY`，重试计数递增，恢复后 `SENT` |
| 10 | 经销商 A | 登录，仅查看本店库存/流水/订单并登记到货入库与销售出库 | 看不到经销商 B 与工厂仓数据；操作人与时间入流水 |
| 11 | 管理员 | 打开总部看板 | 订单数、待发货、库存总量/可用量、缺货/超时提示与当前数据一致 |
| 12 | 管理员 | 取消一笔 `ALLOCATED` 未发货订单 | 锁库全部释放，`RELEASE` 流水，订单 `CANCELLED` |
| 13 | 任意 | 打开审计列表 | 审核、取消、库存调整、模拟入口等关键动作均有审计记录 |

#### 2.6.6 现在测不了、需要后期补齐的部分

- 真实平台接入（OAuth 授权、签名、拉单频率限制、平台商品 SKU 编码规则）与真实 ERP 字段：二期在适配器内实现，用对方沙箱 + 录制报文 fixture 做契约测试；业务侧只验证"端口契约不变、`mode=http` 切换后同一测试集通过"。
- 平台侧发货状态回传与平台实时库存同步：二期同一 `ChannelOrderPort` 扩展回调端口，本期模拟侧只做本地状态记录。

### 2.7 资源与容量（个人学习用途）

- 服务器现状：4 vCPU、3.6 GiB 内存、swap 1.9 GiB；容器占 app≈457Mi、keycloak≈556Mi、kafka≈714Mi、postgres≈76Mi、redis≈5.5Mi。
- `retail` 作为现有单体内的模块，不新增 JVM 或容器；单人访问下预计常驻内存增加约 50–100 MiB，CPU 与磁盘增量可忽略。
- 因此**无需升级服务器**，也不需要为零售做压测、容量规划或高可用；但仍保留并发锁库、库存不变量等正确性测试（防止学习中写下错误实现）。
- 若服务器启用外置 Casbin 策略（`.env` 的 `CASBIN_POLICY_DIR=/etc/triagedeck/casbin`），**必须同步更新宿主 `policy.csv`**（加入 `retail` 行并重启/调 `POST /api/admin/casbin/reload`），否则零售接口会 403；否则可不设 `CASBIN_POLICY_DIR`，直接使用 jar 内默认策略。
- 部署时只需留意不挤占 Keycloak/Kafka（容器不重启、健康检查保持 `UP`）；看板聚合与流水查询仍按计划加索引与分页，属良好实践而非性能压力所需。
- 二期（如真的对外使用）再评估内存上限、压测与资源升级。

---

## 3. 领域模型与不变量

### 3.1 实体清单

| 实体 | 说明 | 关键唯一约束 |
|---|---|---|
| `Dealer` | 经销商 | `code` 唯一 |
| `RetailUserScope` | 用户与经销商 / 节点 / 角色范围 | `(user_id, dealer_id, node_id)` 唯一 |
| `InventoryNode` | 工厂仓 / 经销商店面 | `(node_type, code)` 唯一 |
| `ChannelShop` | 平台网店 | `(channel, external_shop_id)` 唯一 |
| `Product` / `SkuMapping` | ERP 商品、平台 SKU 映射 | `(channel, shop_id, external_sku)` 唯一，仅一条 ACTIVE 映射 |
| `RetailOrder` / `RetailOrderLine` | 销售订单 / 行 | `(channel, shop_id, external_order_no)` 唯一 |
| `InventoryBalance` | 节点 + SKU 余额 | `(node_id, sku_code)` 唯一 |
| `InventoryLedger` | 只增库存流水 | `id` 主键，无更新 / 删除接口 |
| `StockReservation` | 锁库记录 | `(order_id, order_line_id, node_id, sku_code)` 唯一或按一次分配一行 |
| `Outbound` / `OutboundLine` | 出库单 / 行 | `outbound_no` 唯一 |
| `DeliveryInstall` | 配送安装单 | `outbound_id` 唯一 |
| `ErpOutbox` | ERP 回传发件箱 | `(aggregate_type, aggregate_id, event_type)` 唯一，防重复入队 |
| `IntegrationInbox` | 渠道 / ERP 幂等收件箱 | `(source, idempotency_key)` 唯一 |

### 3.2 关键不变量（必须测试）

- **I-R1**：`available = on_hand - reserved`，任何时刻 `reserved >= 0`、`available >= 0`。
- **I-R2**：每次库存变化（入库、出库、调整、锁库、释放、核销）必然产生一条 `retail_inventory_ledger`；`on_hand` 必须等于流水 `qty_delta` 之和（按节点 + SKU）。
- **I-R3**：锁库只能扣 `available`，使用条件更新（`where on_hand - reserved >= ?`）或等价单语句，禁止先查后改。
- **I-R4**：同一渠道订单重复推送只落一单；重复请求返回已存在订单，不重复锁库、不重复出库。
- **I-R5**：同一 ERP / 渠道幂等键只生效一次；`IntegrationInbox` 唯一索引兜底。
- **I-R6**：订单、出库、配送状态只能按状态机流转；非法流转返回契约错误，不改变数据。
- **I-R7**：经销商数据范围在服务层强制过滤；越权读取返回 404 或 403（统一按契约），不泄露存在性。
- **I-R8**：未建立 ACTIVE SKU 映射的平台 SKU 不得进入分配 / 履约。
- **I-R9**：取消未发货订单必须释放全部有效锁库；已发货订单不能取消（走售后，二期）。
- **I-R10**：ERP outbox 事件必须与业务变更同事务写入；投递失败不回滚业务，只重试并记录次数。

### 3.3 状态机

```mermaid
stateDiagram-v2
    [*] --> PENDING_REVIEW: 渠道订单接入
    PENDING_REVIEW --> ALLOCATED: 审核通过并完成分仓锁库
    PENDING_REVIEW --> CANCELLED: 审核拒绝/取消
    ALLOCATED --> FULFILLING: 生成出库任务
    ALLOCATED --> CANCELLED: 未发货取消(释放锁库)
    FULFILLING --> COMPLETED: 签收完成
    FULFILLING --> CANCELLED: 发货前取消(释放/核销回滚)
    COMPLETED --> [*]
    CANCELLED --> [*]
```

- 出库单：`CREATED → PICKING → PACKED → SHIPPED`；`SHIPPED` 前可 `CANCELLED`（需释放锁库）。
- 锁库：`RESERVED → CONSUMED`（出库核销）或 `RESERVED → RELEASED`（取消 / 释放）。
- 配送安装：`PENDING_APPOINTMENT → APPOINTED → DELIVERING → INSTALLING → SIGNED`；任意未签收状态可记录 `EXCEPTION`。

### 3.4 数据范围模型

- JWT 角色 → Casbin 权限（能做什么）。
- 应用内 `retail_user_scope` → 数据范围（能看哪些经销商 / 节点）。
- 服务层 `RetailDataScope` 枚举语义：
  - `ALL`：总部管理员 / 总部运营。
  - `DEALER_SCOPED`：经销商账号，仅绑定 `dealer_id` 的节点、订单、流水。
  - `NODE_SCOPED`：工厂仓人员，仅绑定 `node_id` 的任务与库存。
- 所有 Controller 只传 `Principal` / 当前用户 ID，由服务层解析范围并强制加入查询条件；禁止前端传入 `dealerId` 绕过。

---

## 4. 一期 DDL 草案（需确认后才写 Flyway）

> 以下为讨论草案，最终列名、类型、索引以 `docs/retail/contract-v1.md` 为准，且必须经用户确认后才能落 `app/src/main/resources/db/migration/V26__retail_*.sql`。
> 所有时间使用 `timestamptz`，Java 使用 `Instant`；主键 `UUID`。

### 4.1 主数据与范围

- `retail_dealer`：`id`、`code`、`name`、`region`、`status`、`created_at`、`updated_at`。
- `retail_user_scope`：`id`、`user_id`、`dealer_id`(可空)、`node_id`(可空)、`scope_type`、`created_at`；唯一约束防重复。
- `retail_inventory_node`：`id`、`node_type`(`FACTORY_WAREHOUSE`/`DEALER_STORE`)、`code`、`name`、`dealer_id`(工厂仓为空)、`region`、`status`、`created_at`、`updated_at`；唯一 `(node_type, code)`。
- `retail_channel_shop`：`id`、`channel`(`JD`/`TMALL`/`DOUYIN`)、`external_shop_id`、`name`、`auth_status`、`owner`、`created_at`、`updated_at`；唯一 `(channel, external_shop_id)`。

### 4.2 商品与映射

- `retail_product`：`id`、`erp_sku_code`、`name`、`spec`、`unit`、`status`、`created_at`、`updated_at`；唯一 `erp_sku_code`。
- `retail_sku_mapping`：`id`、`channel`、`shop_id`、`external_sku`、`erp_sku_code`、`status`(`ACTIVE`/`DISABLED`)、`created_at`、`updated_at`；唯一 `(channel, shop_id, external_sku)`，服务层保证同一外部 SKU 只有一条 ACTIVE。

### 4.3 订单与库存

- `retail_order`：`id`、`channel`、`shop_id`、`external_order_no`、`status`、`buyer_name`(脱敏可空)、`receiver_region`、`cancel_reason`、`created_at`、`updated_at`；唯一 `(channel, shop_id, external_order_no)`。
- `retail_order_line`：`id`、`order_id`、`line_no`、`external_sku`、`erp_sku_code`(映射后写入)、`qty`、`allocated_node_id`、`created_at`。
- `retail_inventory_balance`：`id`、`node_id`、`sku_code`、`on_hand`、`reserved`、`version`、`updated_at`；唯一 `(node_id, sku_code)`；非负检查约束。
- `retail_inventory_ledger`：`id`、`node_id`、`sku_code`、`biz_type`(`INBOUND`/`OUTBOUND`/`ADJUST`/`RESERVE`/`RELEASE`/`CONSUME`)、`biz_no`、`qty_delta`、`on_hand_after`、`reserved_after`、`operator_id`、`occurred_at`、`trace_id`；索引 `(node_id, sku_code, occurred_at desc)`。
- `retail_stock_reservation`：`id`、`order_id`、`order_line_id`、`node_id`、`sku_code`、`qty`、`status`(`RESERVED`/`RELEASED`/`CONSUMED`)、`created_at`、`updated_at`；索引按订单与状态。

### 4.4 履约与集成

- `retail_outbound`：`id`、`outbound_no`、`order_id`、`node_id`、`status`、`carrier`、`tracking_no`、`shipped_at`、`created_at`、`updated_at`；唯一 `outbound_no`。
- `retail_outbound_line`：`id`、`outbound_id`、`order_line_id`、`sku_code`、`qty`。
- `retail_delivery_install`：`id`、`outbound_id`(唯一)、`status`、`appointment_at`、`delivered_at`、`installed_at`、`signed_at`、`exception_type`、`remark`、`created_at`、`updated_at`。
- `retail_erp_outbox`：`id`、`aggregate_type`、`aggregate_id`、`event_type`、`payload`(jsonb)、`status`(`PENDING`/`SENT`/`RETRY`/`DEAD`)、`retry_count`、`next_retry_at`、`created_at`、`updated_at`；唯一 `(aggregate_type, aggregate_id, event_type)`。
- `retail_integration_inbox`：`id`、`source`(`CHANNEL`/`ERP`)、`idempotency_key`、`payload`(jsonb)、`status`、`received_at`、`processed_at`；唯一 `(source, idempotency_key)`。

### 4.5 迁移编号

- 当前最新迁移为 `V25__clear_task_recognize_prompt.sql`；零售迁移顺延为 `V26__retail_master.sql`、`V27__retail_order_inventory.sql`、`V28__retail_fulfillment_integration.sql`（编号与拆分在确认后定稿）。
- 落地前必须：先写 `docs/retail/contract-v1.md` 与 ADR → 用户确认 DDL → 再写迁移。

---

## 5. 接口与权限草案

> 字段级契约见后续 `docs/retail/contract-v1.md`；本文只列端点与权限地图，便于拆任务。

### 5.1 Casbin 权限增量

| 角色 | 权限 |
|---|---|
| `admin` | `retail, read`、`retail, write`、`retail, configure` |
| `operator`（电商运营） | `retail, read`、`retail, write` |
| `warehouse`（工厂仓） | `retail, read`、`retail, fulfill` |
| `dealer`（经销商） | `retail, read`、`retail, store_operate` |

- 需要同步更新 `security/src/main/resources/casbin/policy.csv` 与 Keycloak realm 角色映射（增量，不改现有角色权限）。
- 新增权限只控制“动作”；数据范围由服务层 `RetailDataScope` 控制。
- **领域隔离约束**：学习中心 `learner` 只能访问 `learn`，零售角色（`retail-operator` / `retail-warehouse` / `retail-dealer` 等）只能访问 `retail`，彼此不得互相授予 `alert` / `audit` / `ai` / `guestbook` / `weather` 等其他领域权限。如果后期确实需要跨领域访问，必须单独提出申请，经确认后以 ADR + `policy.csv` 增量变更落地，不得随功能顺带开通。
- 测试锁定：`PermissionServiceTest` 已有 `should_deny_other_domains_for_learner()`；R1.5 落地零售角色后，补对称断言“零售角色对 `alert`/`audit`/`ai`/`learn`/`guestbook` 均不允许、`learner` 对 `retail` 不允许”。

### 5.2 接口清单草案

| 编号 | 方法路径 | 权限 | 一期用途 |
|---|---|---|---|
| R-1 | `GET /api/retail/me` | `retail:read` | 当前用户角色与数据范围 |
| R-2 | `GET/POST /api/retail/dealers` | `retail:read` / `configure` | 经销商维护 |
| R-3 | `GET/POST /api/retail/nodes` | `retail:read` / `configure` | 工厂仓 / 门店维护 |
| R-4 | `GET/POST /api/retail/shops` | `retail:read` / `configure` | 网店维护 |
| R-5 | `GET/POST /api/retail/sku-mappings` | `retail:read` / `write` | 平台 SKU 映射 |
| R-6 | `POST /api/retail/channel/orders/ingest` | `retail:ingest`（服务 / 模拟） | 渠道订单幂等接入 |
| R-7 | `GET /api/retail/orders`、`GET /api/retail/orders/{id}` | `retail:read` | 订单列表 / 详情 |
| R-8 | `POST /api/retail/orders/{id}/approve` | `retail:write` | 审核 + 分仓锁库 |
| R-9 | `POST /api/retail/orders/{id}/cancel` | `retail:write` | 取消并释放锁库 |
| R-10 | `GET /api/retail/inventory/balances` | `retail:read` | 余额查询 |
| R-11 | `GET /api/retail/inventory/ledger` | `retail:read` | 流水查询 |
| R-12 | `POST /api/retail/inventory/inbound` | `retail:write` / `store_operate` | 入库 |
| R-13 | `POST /api/retail/inventory/adjust` | `retail:write` / `store_operate` | 盘点调整 |
| R-14 | `GET /api/retail/outbounds` | `retail:read` | 出库单列表 |
| R-15 | `POST /api/retail/outbounds/{id}/advance` | `retail:fulfill` | 拣货 / 复核 / 发货推进 |
| R-16 | `GET /api/retail/deliveries`、`POST /api/retail/deliveries/{id}/advance` | `retail:read` / `fulfill` | 配送安装推进 |
| R-17 | `GET /api/retail/dashboard/summary` | `retail:read` | 总部看板 |
| R-18 | `POST /api/retail/erp/mock/sync-products` | `retail:configure` | 触发模拟 ERP 商品同步 |
| R-19 | `POST /api/retail/sim/channel-orders` | `retail:configure` | 模拟渠道下单（校验/幂等与真实入口同管道） |
| R-20 | `POST /api/retail/sim/erp/fail-next` | `retail:configure` | 注入接下来 N 次 ERP 投递失败，验证重试 / DEAD |
| R-21 | `GET /api/retail/erp/outbox`、`GET /api/retail/erp/receipts` | `retail:read` | 查看 ERP 回传状态与本地 ERP 收到的单据 |
| R-22 | `GET /api/retail/local-erp/products`（仅模拟页使用） | `retail:configure` | 查看本地 ERP 商品目录种子 |

### 5.3 错误码草案

统一 envelope `{"code","message","traceId"}`。草案错误码：

- `RETAIL_ORDER_NOT_FOUND`（404）
- `RETAIL_INVALID_STATE_TRANSITION`（409）
- `RETAIL_SKU_UNMAPPED`（422 / 409，按契约）
- `RETAIL_INSUFFICIENT_STOCK`（409）
- `RETAIL_DATA_SCOPE_FORBIDDEN`（403）
- `RETAIL_NODE_NOT_FOUND`（404）
- `RETAIL_DUPLICATE_MAPPING`（409）
- `RETAIL_OUTBOUND_NOT_FOUND`（404）

---

## 6. 子域名与部署改造清单

### 6.1 Nginx

- 新增 `deploy/nginx/triagedeck-retail.conf`，结构参照 `triagedeck-learn.conf`：
  - 80 → 301 `https://retail.kevivian.com$request_uri`。
  - 443 证书：`/etc/letsencrypt/live/retail.kevivian.com/{fullchain,privkey,chain}.pem`。
  - 仅放行 §2.3 列出的 location，其余 `return 404;`。
  - 继承 `triagedeck-proxy.conf` snippet。
- `scripts/install-reverse-proxy.sh`：
  - 变量 `RETAIL_DOMAIN="retail.kevivian.com"`。
  - 参数 `--retail-domain <domain>` 与 `--no-retail`。
  - `render_retail_conf`、`install_retail_site`、`remove_retail_site`，与 learn 对称。
  - 证书申请、`nginx -t`、reload 与结尾验证提示。
  - 默认安装零售站点；`--no-retail` 可关闭。

### 6.2 Keycloak

- `keycloak/realm-export.json` 中 `triagedeck-spa`：
  - `redirectUris` 追加：`https://retail.kevivian.com/retail/callback`、`http://localhost:5175/callback`、`http://127.0.0.1:5175/callback`。
  - `webOrigins` 追加：`https://retail.kevivian.com`、`http://localhost:5175`、`http://127.0.0.1:5175`。
  - `attributes["post.logout.redirect.uris"]` 追加 `https://retail.kevivian.com/*` 与本地 5175 路径。
  - 新增角色（如果 Keycloak 角色映射需要）：`retail-operator`、`retail-warehouse`、`retail-dealer`；不修改现有 `admin`/`operator`/`viewer`/`learner` 行为。
- 已部署环境用 `scripts/sync-keycloak-client.sh` 或 Keycloak Admin 控制台增量同步，不写死密钥。
- 前端禁止请求 Keycloak Admin API；登录只走 OIDC + PKCE。

### 6.3 运行期配置与 Compose

- `compose.server.yml` 增加：`APP_RETAIL_URL: ${APP_RETAIL_URL:-https://retail.kevivian.com}`。
- 后端 `RuntimeConfig` 响应增加 `retailUrl`（对应 `app.retail.site-url` / `APP_RETAIL_URL`）。
- 前端 `runtimeConfig.ts` 增加 `retailBaseUrl()` / `retailEntryHref()`；本地 dev 回退到 `/retail/index.html`。
- 官网/控制台如需入口按钮，后续再加；一期不强制改官网。

### 6.4 前端入口

- `frontend/vite.config.ts`：
  - `input` 增加 `retail: "retail/index.html"`。
  - `runtimeConfigPlugin` 增加 `retailRoot` 参数，本地 5175 模拟子域根路径：`/`、`/callback` 改写为 `/retail/index.html`。
  - 生产回调 `/retail/callback` 与本地根路径回调都要能被 dev server 处理。
- `frontend/package.json` 增加：
  - `"dev:retail": "VITE_DEV_BACKEND=https://app.kevivian.com VITE_DEV_RETAIL_ROOT=true vite --port 5175 --strictPort"`（是否连接远端后端在实施时按本地开发习惯确认）。
- `app/src/main/java/com/triagedeck/app/config/SpaWebConfig.java`：
  - 增加 `registry.addViewController("/retail/callback").setViewName("forward:/retail/index.html");`。
- `frontend/src/retail/userManager.ts`：
  - 复用 `triagedeck-spa`；
  - 生产 `redirect_uri = ${origin}/retail/callback`；本地 `VITE_DEV_RETAIL_ROOT=true` 时 `${origin}/callback`（与控制台/学习中心相同模式）；
  - `InMemoryWebStorage` + 手动/静默续期策略与 learn 保持一致。

### 6.5 前置条件（部署前必须确认）

1. `retail.kevivian.com` 添加指向服务器公网 IP 的 DNS A 记录。
2. 确认该子域在 `kevivian.com` 备案范围内。
3. 服务器执行：

```bash
sudo ./scripts/install-reverse-proxy.sh --email <邮箱> --retail-domain retail.kevivian.com
```

4. 证书申请（二选一）：

**方式 A（推荐，脚本自动）**：上面的 `install-reverse-proxy.sh --email <邮箱>` 在发现 `/etc/letsencrypt/live/retail.kevivian.com/fullchain.pem` 不存在时，会自动：
- 临时写一个 80 端口 ACME 站点到 `/etc/nginx/sites-available/triagedeck-bootstrap`；
- 执行 `certbot certonly --webroot -w /var/www/certbot -d retail.kevivian.com --email <邮箱> --agree-tos --non-interactive`；
- 成功后删除临时站点，再安装 `triagedeck-retail` 正式站点并 reload nginx。

**方式 B（手工）**：

```bash
# 1) 先确保 DNS 已解析到服务器公网 IP，安全组/防火墙放行 80、443
dig +short retail.kevivian.com          # 应返回 1.15.146.245
# 2) 申请证书（nginx 插件方式；若 nginx 站点还没装，先看方式 A）
sudo certbot certonly --nginx -d retail.kevivian.com --email <邮箱> --agree-tos
# 3) 再执行脚本安装站点（此时证书已存在，脚本跳过申请）
sudo ./scripts/install-reverse-proxy.sh --retail-domain retail.kevivian.com
```

- 证书路径必须与 `deploy/nginx/triagedeck-retail.conf` 一致：
  `/etc/letsencrypt/live/retail.kevivian.com/{fullchain,privkey,chain}.pem`。
- 续期：certbot 的 systemd timer 会自动续期；确认执行 `sudo certbot renew --dry-run` 通过，`sudo systemctl reload nginx`。
- 腾讯云环境注意：80 是否可达受备案/SNI 拦截影响；若公网 80/443 被拦截，Let's Encrypt HTTP-01 会失败，需要先解决备案或改用 DNS-01（`--manual --preferred-challenges dns`）申请证书。

5. 验收：

```bash
curl -sI https://retail.kevivian.com/                         # 200，零售 SPA
curl -s  https://retail.kevivian.com/runtime-config.js        # 含 keycloakUrl / retailUrl
curl -sI https://retail.kevivian.com/api/alerts/active        # 404
curl -sI https://retail.kevivian.com/api/retail/me            # 401（未带 token）
openssl s_client -connect retail.kevivian.com:443 -servername retail.kevivian.com </dev/null | openssl x509 -noout -subject -issuer -dates
```

浏览器：访问 `https://retail.kevivian.com/` → 登录 → 回调到 `/retail/callback` → 进入零售页面。

---

## 7. 分阶段实施任务（R0–R8）

> 每个任务完成后在 §9 更新状态；提交按仓库约定 `retail(Rx): <摘要>`，并在 `docs/ai-log/` 记录。R0 与 DDL 确认前不得动业务代码。

### R0：文档、契约与确认门

- [x] **R0.1 新增 ADR**：`docs/adr/0140-retail-platform-solution-a.md`。
  - 内容：背景、方案 A 决策、子域决策、契约 / 代码改动清单、测试计划、替代方案、后果、提交记录位。
- [x] **R0.2 零售需求范围**：`docs/retail/requirements-v1.md`，把 §1.2 / §1.3 转成可验收条目与 US 编号（沿用需求编号风格或新增 `US-R*`）。
- [x] **R0.3 字段级契约**：`docs/retail/contract-v1.md`，固化枚举、错误码、限制表、表逐列、每个接口入参/返回、Casbin 权限、脱敏规则。
- [x] **R0.4 零售 LLD**：`docs/lld/06-retail.md`，严格按 `docs/lld/00-lld-template.md` 9 节填写。
- [ ] **R0.5 DDL 确认**：把 §4 草案发给用户确认；确认后再进入 R1 的 Flyway。
- [x] **R0.6 测试用例先行**（用例清单见 LLD §9，测试骨架随实现补充）：为状态机、库存不变量、幂等、数据隔离写出测试用例清单（可先写测试骨架，不接实现）。
- 验收：上述文档评审通过；用户明确确认 DDL 与子域；`docs/00-index.md` 视需要补入口。

### R1：工程骨架与子域入口

- [x] **R1.1 Gradle**：新增 `retail/build.gradle.kts`；`settings.gradle.kts` include `"retail"`；`app/build.gradle.kts` 增加 `implementation(project(":retail"))`。
- [x] **R1.2 Dockerfile**：增加 `COPY --chown=gradle:gradle retail retail`；运行 `./scripts/check-dockerfile-modules.sh` 通过。
- [x] **R1.3 ArchUnit**：`retail/src/test/java/com/triagedeck/retail/RetailArchitectureTest.java`，断言 `retail` 不依赖其他业务模块内部包、Controller 不注入 Repository 等。
- [x] **R1.4 Flyway**（DDL 确认后）：`V26__retail_master.sql`、`V27__retail_order_inventory.sql`、`V28__retail_fulfillment_integration.sql`；`app/src/main/resources/db/migration/` 是 SQL 唯一副本。
- [x] **R1.5 权限增量**：`security/src/main/resources/casbin/policy.csv` 与 `model.conf`（如需）增加零售权限；Keycloak realm 角色增量。
- [x] **R1.6 子域**：按 §6 完成 `triagedeck-retail.conf`、`install-reverse-proxy.sh`、Keycloak redirect URIs、Compose `APP_RETAIL_URL`、后端 runtime-config、`SpaWebConfig`、Vite 第四入口与 `dev:retail`。
- [x] **R1.7 骨架 Controller**：`GET /api/retail/me` 返回当前用户与范围（最小可用）。
- 验收：`./gradlew :retail:test`、`:app:test` 通过；`npm run build` 产出零售入口；`/retail/callback` 转发测试通过；ArchUnit 红绿可见。

### R2：主数据、映射与数据范围

- [x] **R2.1 主数据 CRUD**：经销商、库存节点（工厂仓 / 门店）、渠道网店。
- [x] **R2.2 用户范围**：`retail_user_scope` 与 `RetailDataScope` 解析；服务层强制范围过滤。
- [x] **R2.3 商品映射**：模拟 ERP 商品同步、平台 SKU 映射维护；重复映射冲突处理。
- [x] **R2.4 审计**：主数据与映射变更接入 `@Auditable`。
- 测试：经销商 A 读不到 B 的节点；重复映射 409；未映射 SKU 标识可查询。
- 验收：`/api/retail/dealers`、`/nodes`、`/shops`、`/sku-mappings` 的权限与数据范围测试通过。

### R3：库存账本、锁库与并发

- [x] **R3.1 余额与流水**：`InventoryService` 的入库、盘点调整、余额查询、流水查询；每次变化写 ledger。
- [x] **R3.2 锁库 / 释放 / 核销**：条件更新扣 `available`；取消释放；出库核销；写对应流水。
- [x] **R3.3 并发测试**：并发锁库不超卖；重复释放幂等；余额不为负。
- [x] **R3.4 数据范围**：余额与流水按范围过滤。
- 测试：`should_not_oversell_when_concurrent_reservations()`、`should_keep_on_hand_equal_ledger_sum()`、`should_release_reservation_when_order_cancelled()`。
- 验收：库存相关单测与集成测试通过；条件更新 SQL 可审计。

### R4：订单接入与订单状态机

- [x] **R4.1 幂等接入**：`POST /api/retail/channel/orders/ingest`，唯一键 `(channel, shop_id, external_order_no)`；重复请求返回已存在订单。
- [x] **R4.2 审核 / 取消**：订单审核通过后映射 SKU、分配节点（工厂仓优先）、锁库；取消释放锁库。
- [x] **R4.3 状态机**：非法流转返回 `RETAIL_INVALID_STATE_TRANSITION`。
- [x] **R4.4 订单查询**：列表 / 详情，支持按状态、平台、店铺、节点筛选，范围过滤。
- 测试：重复推送只落一单；未映射 SKU 拒绝；库存不足拒绝或标记；取消后锁库释放。
- 验收：模拟下单到 `ALLOCATED` 全链路测试通过。

### R5：出库、配送安装

- [x] **R5.1 出库单**：分配后生成 `Outbound` 与行；订单进入 `FULFILLING`。
- [x] **R5.2 仓库作业**：拣货、复核、发货状态推进；发货时核销锁库、扣减 `on_hand` 并写流水。
- [x] **R5.3 配送安装**：创建配送安装单；预约、配送、安装、签收推进；记录异常。
- [x] **R5.4 订单完成**：签收后订单 `COMPLETED`。
- 测试：发货前取消释放锁库；发货后不能取消；签收后订单完成；非法配送状态流转失败。
- 验收：订单 → 出库 → 发货 → 签收 → 完成闭环测试通过。

### R6：模拟 ERP 集成与对账基础

- [x] **R6.1 端口与模拟实现**：`ErpGatewayPort` + `LocalErpAdapter`（本地 ERP 镜像表 `retail_local_erp_product` / `retail_local_erp_receipt`）；模拟 ERP 商品同步与失败注入、回传记录页面；`scripts/seed-retail-demo.sh` 种子脚本。
- [x] **R6.2 Outbox**：订单审核、出库发货、签收结果与业务同事务写入 `retail_erp_outbox`；定时投递，失败重试，超过阈值 `DEAD`。
- [x] **R6.3 Inbox**：模拟 ERP / 渠道回调按 `(source, idempotency_key)` 幂等处理。
- [x] **R6.4 基础对账视图**：`PENDING / SENT / RETRY / DEAD` 数量与失败原因。
- 测试：同一事件不重复入队；投递失败重试不重复业务；重复回调只生效一次。
- 验收：订单 / 出库 / 签收均产生 outbox 并可查询投递状态。

### R7：前端 `retail.kevivian.com`

- [x] **R7.1 入口与登录**：`frontend/retail/index.html`、`src/retail/main.tsx`、`userManager.ts`、`RetailApp.tsx`；登录 / 回调 / 退出。
- [x] **R7.2 API 与类型**：`docs/api/openapi.yaml` 增加零售端点；运行 `openapi-typescript` 更新 `schema.d.ts`；`src/retail/api.ts` + TanStack Query hooks。
- [x] **R7.3 页面**：
  - 总部看板（摘要 + 异常提示）
  - 订单中心（列表、详情、审核、取消、出库 / 配送进度）
  - 商品映射
  - 库存中心（余额、流水、入库、调整）
  - 经销商视角（仅本店）
  - 履约（出库推进、配送安装推进）
- [x] **R7.4 权限与范围 UI**：根据 `/api/retail/me` 隐藏不可用操作；页面不承担安全隔离，仅改善体验。
- [x] **R7.5 样式与响应式**：沿用 `shared/theme.css` 和手写 CSS，不引新 UI 框架。
- 验收：`cd frontend && npm run typecheck && npm run build` 通过；本地 `dev:retail` 5175 登录与关键页面 smoke。

### R8：看板、测试收尾与发布

- [ ] **R8.1 看板聚合**：订单数 / 待发货 / 库存总量 / 可用量 / 缺货与超时提示，按平台、店铺、节点、经销商聚合（范围过滤）。
- [ ] **R8.2 回归测试**：`./gradlew :retail:test`、`:app:test`、相关模块测试；ArchUnit 全绿。
- [ ] **R8.3 本地 CI 门禁**：推送前执行 `python3 .github/skills/local-pipeline-test/scripts/run_master_pipeline_test.py`，通过再推送。
- [ ] **R8.4 文档回填**：更新 `docs/traceability.md`、`docs/ai-log/`、ADR 提交记录；更新本计划 §9 与状态。
- [ ] **R8.5 部署验收**：按 §6.5 完成子域验收；确认 `https://app.kevivian.com` 与 `https://learn.kevivian.com` 无回归。

---

## 8. 测试与验收矩阵

| 类型 | 必测用例 | 失败必须变红的关键断言 |
|---|---|---|
| 库存不变量 | 并发锁库、释放、核销、盘点 | `available >= 0`；`on_hand == sum(qty_delta)`；无负余额 |
| 订单幂等 | 同渠道同订单重复推送 | 只存在 1 条订单；不重复锁库 |
| 状态机 | 非法流转、取消后发货 | 返回契约错误；数据不变 |
| 数据隔离 | 经销商 A / B 互读、仓管越权 | 服务层拒绝；不泄露存在性 |
| 领域隔离 | `learner` 访问零售 / 零售角色访问告警、审计、学习、AI | Casbin 全拒绝（403）；跨领域访问须单独申请 |
| 映射 | 未映射 SKU、重复映射 | 拒绝履约；重复映射 409 |
| 集成 | outbox 重试、inbox 重放 | 业务只生效一次；重试不重复写流水 |
| 模块边界 | ArchUnit | `retail` 不依赖其他业务模块内部 |
| 子域 | `/retail/callback`、nginx 白名单 | 非 `/api/retail/` 接口 404；回调正确转发 |
| 前端 | typecheck、build、smoke | 无 `any`、无 `@ts-ignore`、无 localStorage token |

验收命令（实施后）：

```bash
./gradlew :retail:test :app:test
cd frontend && npm run typecheck && npm run build
./scripts/check-dockerfile-modules.sh
python3 .github/skills/local-pipeline-test/scripts/run_master_pipeline_test.py
```

---

## 9. 实施进度

> 状态取值：`待开始` / `进行中` / `已完成` / `阻塞`。每完成一项补日期、提交号或 ADR 编号。

| 阶段 | 任务 | 状态 | 日期 / 提交 / 备注 |
|---|---|---|---|
| R0 | 计划文档（本文） | 已完成 | 2026-12-22 |
| R0 | 细化技术栈、复用地图、无外部接口模拟/测试方案（§2.4–§2.6） | 已完成 | 2026-12-23 |
| R0 | 明确个人学习定位与资源评估（§2.7） | 已完成 | 2026-12-23 |
| R0 | ADR-0140 方案与子域决策 | 已完成 | 2026-12-23 |
| R0 | 需求范围 `docs/retail/requirements-v1.md` | 已完成 | 2026-12-23 |
| R0 | 字段契约 `docs/retail/contract-v1.md` | 已完成 | 2026-12-23 |
| R0 | 零售 LLD `docs/lld/06-retail.md` | 已完成 | 2026-12-23 |
| R0 | DDL 确认（用户确认门） | 待开始 | 阻塞 R1.4 |
| R1 | `:retail` 模块与 Dockerfile | 已完成 | 2026-12-23 |
| R1 | ArchUnit 边界测试 | 已完成 | 2026-12-23 |
| R1 | Flyway V26–V28 | 已完成（SQL 已写，待 Docker 可用时跑迁移校验） | 2026-12-23 |
| R1 | 权限 / Keycloak 增量 | 已完成 | 2026-12-23 |
| R1 | `retail.kevivian.com` 子域改造 | 已完成（代码/配置；部署仍需 DNS / 备案 / 证书） | 2026-12-23 |
| R2 | 主数据、映射与数据范围 | 已完成（后端；前端页面待 R7） | 2026-12-23 |
| R3 | 库存账本、锁库与并发 | 已完成（单元测试；真库并发 IT 待 Docker 可用时补） | 2026-12-23 |
| R4 | 订单接入与状态机 | 已完成 | 2026-12-23 |
| R5 | 出库、配送安装 | 已完成 | 2026-12-23 |
| R6 | 模拟 ERP 集成与对账基础 | 已完成 | 2026-12-23 |
| R7 | 前端 `retail.kevivian.com` | 已完成（手写 types；openapi.yaml 待补） | 2026-12-23 |
| R8 | 看板、测试收尾与发布 | 待开始 | |

---

## 10. 风险、待确认与更新约定

### 10.1 风险与前置确认

- **DDL 未确认**：`§4` 只是草案，确认前不得写迁移。
- **子域前提**：DNS A 记录、备案范围、Let's Encrypt 证书未就绪前，`retail.kevivian.com` 不可用；可先在本地 `dev:retail` 5175 开发和验证。
- **模块边界**：一期单 `:retail` 模块，内部按包隔离；边界稳定后再评估拆成方案 B 的多模块。
- **数据范围**：JWT 角色不等于数据范围；必须在服务层强制过滤，避免只靠前端隐藏。
- **依赖**：现有依赖足够完成；任何新增依赖先停下申请并更新 `AGENTS.md` 清单。
- **不回归**：不改现有告警 / 审计 / 学习中心行为与测试断言；Keycloak 只追加 redirect URI 与角色。

### 10.2 更新约定

1. 每完成一项任务，在 §9 补状态、日期与提交号；ADR 底部回填 commit-id 按 `AGENTS.md` 规则，不单独提交推送。
2. 任何 DDL、接口契约或权限模型变化，先更新 `docs/retail/contract-v1.md` 与 ADR，再改代码与本文。
3. 若方案或范围变化（例如改为方案 B / 独立服务），新建 ADR 说明，并更新本文顶部状态与 §1 范围。
4. 任务白名单以对应 ADR / 任务分解为准；不要在本计划之外“顺手重构”。
