# ADR-0141 审计采集器补齐 kc-admin-api 客户端作用域（Keycloak 26.8 Admin REST 修正）

- 状态：已实施
- 日期：2026-12-27
- 影响：`keycloak/realm-export.json`、`docker-compose.yml` 的 `keycloak-init`；服务器 live realm 已同步
- 依赖：ADR-0037（学习中心）、ADR-0140（零售平台）

## 背景

2026-12-27 排查 admin 登录/登出不在审计日志时发现：`KeycloakEventCollector` 每 15 秒调用 Keycloak Admin REST 都返回
`401 Unauthorized`（日志 `action=keycloak_collect_failed ... 401`），游标 `keycloak_cursor.last_event_time` 停在
2026-12-09，之后所有 Keycloak 登录/登出事件（包括 admin）都未采集入 `audit_event`。

直接原因：Keycloak 升级到 26.8.2 后，Admin REST 要求服务账号 token 带 `kc-admin-api` 客户端作用域
（内置 `oidc-admin-api-audience-mapper`，给 token 加上 `https://<host>/admin/realms/<realm>` 受众并声明 `scope` 含
`kc-admin-api`）。`triagedeck-audit-collector` 客户端默认没有该作用域，`aud` 只有 `realm-management`，Admin REST 验证失败返回 401（不是 403）。

## 决策

1. `keycloak/realm-export.json` 的 `triagedeck-audit-collector` 客户端增加 `defaultClientScopes`，包含 `kc-admin-api`。
2. `docker-compose.yml` 的 `keycloak-init` 在每次初始化/部署时幂等执行：查出 collector 客户端与 `kc-admin-api` scope 的 id，
   通过 `kcadm update clients/<id>/default-client-scopes/<scopeId>` 补绑作用域，已存在则无副作用。
3. 服务器 live realm 已通过 SQL/kcadm 补绑并重启 Keycloak 与 app；重启 app 清掉采集器缓存的旧 token 后立即恢复采集。
4. 采集恢复后 `KeycloakEventCollector` 从游标日期（减一天）重新拉取近 500 条事件并按 `source_event_id` 幂等入库，
   admin 的 LOGIN/LOGOUT 可在审计列表看到。

## 契约/代码改动清单

- `keycloak/realm-export.json`：`triagedeck-audit-collector.defaultClientScopes` 增加 `kc-admin-api`
- `docker-compose.yml`：`keycloak-init` 增加 collector 作用域幂等绑定
- `docs/adr/0141-keycloak-admin-api-scope.md`：本 ADR

## 测试计划

- `keycloak-init` 重跑输出 `triagedeck-audit-collector kc-admin-api scope synced`
- app 日志不再出现 `keycloak_collect_failed ... 401`，出现 `action=keycloak_collect processed=...`
- 审计查询 `source='KEYCLOAK'` 能看到 admin 的 `LOGIN`/`LOGOUT`，`keycloak_cursor.last_event_time` 推进到当前时间

## 替代方案

- 继续使用 `realm-management` 角色而不管作用域：Keycloak 26.8 下不可行（Admin REST 401）。
- 用 master realm 管理员账号密码做采集：需保存高权限口令，违背最小权限，不采用。

## 后果

- 正面：登录/登出审计恢复，且新建/重建 realm 也能直接生效。
- 负面：需在客户端配置中显式保留 `kc-admin-api` 默认作用域；未来 Keycloak 升级需关注 Admin API 鉴权变化。

## 提交记录

- commit-id：（待回填）
- 提交信息：`fix(audit): 审计采集器补绑 kc-admin-api 作用域 [ai-generated]`
