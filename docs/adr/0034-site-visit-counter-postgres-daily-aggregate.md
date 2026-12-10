# ADR-0034 站点访问计数：PostgreSQL 日聚合 + 匿名上报端点

- 状态：已实施（仓库侧；服务器需重装根域 nginx site）
- 日期：2026-12-10
- 影响：新增 `:site` 模块；新增迁移 `V3__site_visit.sql`；`security` 公开路径白名单；根域 nginx；官网首页
- 依赖：ADR-0015（共享 Redis 的边界）、ADR-0020（配置默认值）、ADR-0033（根域白名单）

## 评审结论（2026-12-10）

- 计数范围：**只统计官网首页**，控制台本期不计数。
- 存储：**PostgreSQL 日聚合**，不用 Redis。
- **同意新建 `:site` 模块**，访问计数与留言板都放在该模块。

## 背景

任务 #31 要求：记录并展示网站被访问的次数，**每次主动刷新计一次**，并给出「Redis 还是数据库」的建议。

当前约束：

- 官网首页是 app jar 内的静态页（`frontend/landing/index.html`），由根域 nginx 直接反代；
  根域只放行精确白名单（ADR-0033），`/api` 默认 404。
- Redis 与告警摄入队列、告警读缓存共用；`docker-compose.yml` 的 `redis` 服务**没有配置数据卷**，
  容器重建/重启即丢数据；ADR-0015 也明确不能假设它可以被随意淘汰。
- 后端所有 Controller 走 `SecurityFilterChain` + `PermissionInterceptor`：
  未标注 `@RequirePermission` 的 handler 默认 403，匿名请求还会先被 401 拦下。
- 访问量属于低基数累计指标：一天一行足够，不需要逐条明细。

## 决策

### 1. 存储用 PostgreSQL，不用 Redis

理由（按权重排序）：

1. **累计计数不能被重启清零**。Redis 当前无持久化配置，`docker compose up -d --force-recreate redis`
   或服务器重启会丢失全部计数；这是对外展示的业务数据，不是可丢弃的缓存。
2. **避免与摄入队列/缓存抢同一实例**。ADR-0015 已记录共享 Redis 的容量与淘汰边界；
   再引入一个持续写入的计数器不会带来收益，只会扩大故障面。
3. **写入量极小**：一次页面刷新 = 一条 `INSERT ... ON CONFLICT DO UPDATE`，一天最多一行，
   PostgreSQL 完全可以承载，也不需要新增中间件或依赖。
4. **数据可复盘**：按天聚合后可以直接 SQL 出趋势，不需要额外导出。

Redis 方案（`INCR site:visit:total` + `INCR site:visit:YYYY-MM-DD`）只在写入 QPS 达到数据库瓶颈时才有意义；
届时再按「Redis 计数 + 定时落库/对账」单独提 ADR，不在本期做，避免双写一致性问题。

### 2. 日聚合表 `site_visit`

```sql
create table site_visit (
    visit_date date not null,
    visits     bigint not null default 0,
    updated_at timestamptz not null default now(),
    constraint pk_site_visit primary key (visit_date),
    constraint ck_site_visit_visits_non_negative check (visits >= 0)
);
```

写入使用单语句原子 upsert（不做「先查再改」）：

```sql
insert into site_visit (visit_date, visits) values (:visitDate, 1)
on conflict (visit_date) do update
    set visits = site_visit.visits + 1,
        updated_at = now()
returning visits;
```

- 「今天」按 `app.business-zone`（默认 `Asia/Shanghai`）计算，与天气日报日界一致（ADR-0010）。
- 总量：`select coalesce(sum(visits), 0) from site_visit`。
- 不建逐条访问明细：不需要按访客/IP 分析，逐条表会无界增长，也会引入不必要的个人数据。

### 3. 匿名端点（不进入 Casbin）

| 方法与路径 | 语义 | 返回 |
|---|---|---|
| `POST /api/site/visits` | 计数 +1，并返回最新计数 | `SiteVisitView { today, total }` |
| `GET /api/site/visits` | 只读查询，不计数 | 同上 |

- 两个端点都**匿名可访问**，因此没有 Casbin `obj/act`，也不写审计（无操作人）。
- 公开路径必须在**两处**同时放行，缺一处就是 401/403：
  1. `SecurityConfig`：`requestMatchers("/api/site/visits").permitAll()`；
  2. `PermissionWebConfig`：`excludePathPatterns("/api/site/visits")`。
- 这是既有「公开端点白名单」机制的延续（`/runtime-config.js`、`/landing/**` 同样处理），
  ADR 中明确记录该双写点，避免下次新增公开端点时只改一处。
- 数据库不可用时返回标准 `500 INTERNAL_ERROR`；首页对失败静默隐藏计数，不打断页面。

### 4. 计数语义

- 首页入口在挂载时调用一次 `POST /api/site/visits`；**浏览器刷新 = 新页面加载 = 再计一次**。
- 用模块级布尔量防 React StrictMode 的 effect 双执行；语言切换、内部重渲染不重复计数。
- 控制台（`app.kevivian.com`）本期不计数；如后续需要，复用同一端点即可（另开任务）。
- 明确接受「刷量」风险：这是展示型指标，被刷只影响数字本身；本期不做 IP/UA 去重，
  也不存储访客标识（隐私优先）。若后续需要防刷，再加「按 IP 分钟级限流」，需另行 ADR。

### 5. 根域 nginx 精确放行

根域只允许这一个 API 路径，不放开 `/api` 通配：

```nginx
location = /api/site/visits {
    proxy_pass http://127.0.0.1:8080;
    include /etc/nginx/snippets/triagedeck-proxy.conf;
}
```

不放通配的理由：根域仍然只暴露「公开首页 + 公开计数」，`/api/alerts`、`/api/audit` 等继续 404。

### 6. 新增 `:site` 模块承载站点级功能

- `settings.gradle.kts` 增加 `include("site")`；`app` 增加 `implementation(project(":site"))`。
- 依赖方向：`site → platform, security`；**不允许**依赖 `alert/audit/ai/notify`，并加 ArchUnit 断言。
- 为什么建模块：这是业务功能，不能塞进 `platform`（无业务依赖）或 `app`（装配层）；
  后续 #32 留言板也落在同一个 `site` 模块，避免为两个小功能各建一个模块。
- 包结构：`com.triagedeck.site.{api,service,repo}`；计数用 `NamedParameterJdbcTemplate`，
  不建 JPA 实体（没有领域聚合，只有一条计数器）。

## 契约 / 代码改动清单

| 文件 | 改动 |
|---|---|
| `docs/02b-contract.md` | §2 新增 `2.10 site_visit` 逐列；§3 新增 `#20 GET /api/site/visits`、`#21 POST /api/site/visits`；§4 无新错误码 |
| `docs/db/schema-v1.md` | ER/表职责/索引清单加入 `site_visit` |
| `docs/api/openapi.yaml` | 两个 path + `SiteVisitView` schema |
| `app/src/main/resources/db/migration/V3__site_visit.sql` | 建表（唯一 SQL 副本） |
| `settings.gradle.kts`、`site/build.gradle.kts`、`app/build.gradle.kts` | 新模块与装配 |
| `Dockerfile` | **构建阶段 `COPY site site`**：白名单式 COPY 漏一行，镜像仍能构建成功但模块是空的（见 §部署事故） |
| `scripts/check-dockerfile-modules.sh`、`.github/workflows/ci.yml` | CI 校验「每个 Gradle 模块目录都被 COPY」，防止同样的漏行再次上线 |
| `site/src/main/java/com/triagedeck/site/api/SiteVisitController.java` | 两个端点 |
| `site/src/main/java/com/triagedeck/site/service/SiteVisitService.java` | 原子 upsert、今日/总量 |
| `site/src/main/java/com/triagedeck/site/repo/SiteVisitRepository.java` | JDBC 实现 |
| `site/src/test/java/com/triagedeck/site/SiteArchitectureTest.java` | 模块边界 |
| `security/src/main/java/com/triagedeck/security/config/SecurityConfig.java` | `permitAll` |
| `security/src/main/java/com/triagedeck/security/config/PermissionWebConfig.java` | 豁免路径 |
| `deploy/nginx/triagedeck-landing.conf` | 精确反代 `/api/site/visits` |
| `docs/ops/reverse-proxy.md` | 拓扑与验证清单补该路径 |
| `frontend/src/landing/LandingApp.tsx` | 挂载时上报、页脚展示 |
| `frontend/src/landing/landing.css` | 计数样式 |
| `frontend/src/shared/api/apiClient.ts` | `recordSiteVisit()` / `fetchSiteVisits()` |
| `frontend/src/shared/i18n/messages/{zh,en}/landing.ts` | 文案 |
| `docs/00-index.md` | ADR 索引范围更新 |

## 测试计划

1. `./gradlew :site:test`：仓库层用 Testcontainers PostgreSQL 连打两次，断言 `visits` 递增、`total` 正确、
   同一天只有一行。
2. `./gradlew :security:test`：匿名 `POST/GET /api/site/visits` 返回 200；带错误 token 也按匿名处理；
   对照 `/api/alerts/active` 匿名仍 401。
3. `./gradlew build`：全量编译与单测。
4. `cd frontend && npm run typecheck && npm run build`：类型与两入口构建。
5. 容器内 `nginx -t`（本机无 nginx，作为部署前人工步骤）。
5b. `./scripts/check-dockerfile-modules.sh`：断言 `settings.gradle.kts` 里每个模块目录都被 Dockerfile COPY
   （删掉 `COPY ... site site` 时应失败退出）。
6. 本地手工：`curl -s -X POST localhost:8080/api/site/visits` 连续两次，`total` 递增；
   打开 `/landing/index.html` 刷新两次，页脚数字 +2；断网/500 时页脚不显示且页面正常。
7. 线上（重装 site 后）：`curl -s -X POST https://kevivian.com/api/site/visits` 应 200；
   `curl -s -o /dev/null -w '%{http_code}' https://kevivian.com/api/alerts/active` 仍为 404。

## 替代方案

- **Redis `INCR`**：写入最快，但当前 Redis 无持久化卷、与摄入队列/缓存共用实例；计数会随重启丢失。
  仅在写入成为瓶颈时重新评估，并需单独解决持久化与对账。
- **逐条访问表**：可做更细分析，但无界增长、包含时间/IP 等个人数据，且本期需求不需要，拒绝。
- **解析 nginx access log**：不进入应用、无 DDL，但需要额外采集/轮转/入库组件，且根域与控制台日志分散，拒绝。
- **在应用返回首页时计数**：根域首页由 nginx 直接反代静态文件，应用不在请求路径上，无法拦截，拒绝。
- **把功能写进 `app` 模块**：省一个模块，但业务逻辑进入装配层，破坏 AGENTS §3 的分层，拒绝。

## 后果

- 正面：计数持久、可复盘；无新增中间件；写入路径只有一条原子 SQL；与天气日界一致。
- 负面：新增一个匿名写端点（可被刷量，但只影响展示数字）；新增模块与一次 nginx 重装；
  聚合表丢失「谁在什么时候访问」的明细（本期明确不需要）。
- 未处理：控制台访问计数；按 IP/UA 的防刷；跨天时区可配置（当前固定 `app.business-zone`）。

## 部署（需人工执行）

根域 nginx 模板变更不会自动生效：

```bash
sudo ./scripts/install-reverse-proxy.sh --landing-domain kevivian.com
```

### 部署事故：Dockerfile 漏 `COPY site site`（2026-12-10 线上发现）

首次上线后 `POST /api/site/visits` 返回 `{"code":"NOT_FOUND"}`，而同批次的
`GET /api/guestbook/messages` 正常返回 401。两者组合是决定性证据：

- `security` 的新放行规则生效（该路径匿名可达，所以能走到 MVC 而不是 401）；
- 但 `site` 模块的 controller 不存在（否则不会是 404）。

根因：`Dockerfile` 是白名单式 COPY，列出 platform…tools 却没有 `site`。
Gradle 8.x（镜像用 `gradle:8.14.1-jdk21`）对「`include` 了但目录不存在」的模块只告警不失败，
根 `build.gradle.kts` 的 `subprojects { apply(java-library) }` 又给 `:site` 补上 jar 任务，
于是 `:app:bootJar` 成功、`BOOT-INF/lib/site-0.1.0.jar` 是个空 jar。
本地 `./gradlew build` 用的是仓库里真实存在的 `site/`，所以测试全绿——问题只在镜像内暴露。

修复与防回归：

1. `Dockerfile` 构建阶段补 `COPY --chown=gradle:gradle site site`；
2. 新增 `scripts/check-dockerfile-modules.sh`，由 CI 在测试前执行：解析 `settings.gradle.kts`
   的 `include(...)`（含 `projectDir` 重映射，如 `:device-simulator → tools/`），
   逐个断言对应目录已被 COPY，缺失即失败；
3. 复核方式：`docker compose exec app sh -c 'unzip -l /app/app.jar | grep site-'` 应能看到
   `BOOT-INF/lib/site-0.1.0.jar`，且
   `curl -s -o /dev/null -w '%{http_code}\n' -X POST localhost:8080/api/site/visits` 为 200。

## 提交记录

- commit-id：`36ec2cd3e38e267ef401c89366c253721ea0b497`
- 提交信息：`T31-33(site,landing): 官网访问计数、留言板与联系二维码 [ai-generated]`
