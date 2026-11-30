# T-OPS-05 执行记录（app 镜像重建后的容器替换与验证）

- 本任务给模型读了什么：`Dockerfile`（build 阶段 `gradle :app:bootJar`，运行阶段 `eclipse-temurin:21-jre`）、`docker-compose.yml` app 段、`docker images` / `docker inspect` 现场，以及旧/新镜像内 jar 的类清单。
- 一次通过还是返工几次：一次通过。发现「镜像重建了但容器没换」这一隐性坑（`docker compose up -d` 之前未触发重建）。
- 人工改了哪里：镜像重建由人工执行（`docker compose build --no-cache app`）；模型只做校验与容器替换。

## 现场事实

```text
docker images triagedeck-app -q            → 003be4339819（新，26 分钟前）
docker inspect triagedeck-app-1 .Image     → ccb85991a3d1（旧，容器仍是旧镜像）
镜像内 /app/app.jar mtime                   → Nov 30 01:37 UTC（新）
容器内 /app/app.jar mtime                   → Nov 29 23:39 UTC（旧）
```

结论：`build` 只更新了镜像，**运行中的容器不会自动切换**，必须 `up`（或 `--force-recreate`）。

## 新旧镜像是否同一份代码（排除 Gradle 缓存返旧产物）

```text
外层 jar sha256：old 48a7914f…  new d7c3d1ab…（不同，含时间戳差异）
BOOT-INF/lib 各模块 jar 大小：old == new（ai 40848 / audit 40819 / security 22072 / alert 72719 / notify 3714 / platform 17381）
模块内 .class 清单：audit 18/18、alert 49/49、platform 17/17、security 13/13、ai 22/22、notify 2/2 —— 全部 same_list=yes
包布局抽样：com/triagedeck/audit/api/AuditController.class、com/triagedeck/audit/service/AuditQueryService.class（S2 之后的新分层）
```

即：新镜像与旧镜像**源码版本一致**（差异仅 jar 时间戳），没有出现「缓存返回旧产物」的情况。

## 实施

```text
docker compose up -d --force-recreate app     → app Started（postgres/keycloak/kafka 均 Healthy 后才启动）
docker inspect triagedeck-app-1 .Image        → 003be4339819（已与新镜像一致）
```

## 验收

```text
docker compose ps           → app / kafka / keycloak / postgres 全 healthy
/actuator/health            → 200
PKCE 登录（operator）       → authorize 200 → authenticate 302(code) 0.65s → token 200
/api/whoami                 → 200 operator + 6 条权限（alert:read/clear、audit:read、ai:briefing/query、whoami:read）
/api/alerts/active          → 200 total=23
/api/audit/events?from=…    → 200 total=229，eventsCollected=true，含 LOGIN/SUCCESS 事件与脱敏 detail
不带 from 调 /api/audit/events → 400 VALIDATION_FAILED（契约要求 from 必填，符合预期）
./gradlew test --rerun-tasks → BUILD SUCCESSFUL 2m15s，34 tasks executed，63 tests / 0 failures
ArchUnit                    → 7 个 *ArchitectureTest 共 19 条规则，0 failures
```
