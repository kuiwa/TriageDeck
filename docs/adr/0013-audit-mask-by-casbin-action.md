# ADR-0013 审计列表按 Casbin 动作脱敏，策略外置并支持热加载

- 状态：已决策
- 日期：2026-12-04
- 影响：`docs/02b-contract.md §5.1 §5.3 §3 #6 §6`、`docs/api/openapi.yaml`、`docs/lld/01-auth.md`、`docs/lld/03-audit.md`、`AGENTS.md`、Compose 配置、`security` 模块、`audit` 模块、`app/src/main/resources/application.yaml`

## 背景

demo 需要 operator 和 viewer 都能查看审计日志，但只能拿到脱敏数据；admin 拿原始数据。原 `policy.csv` 中三个角色均只有 `audit, read`，没有区分原始与脱敏的授权粒度。此外，策略文件打包进 jar，修改权限必须重启应用，联调阶段低效。

## 决策

1. **按动作不按角色**：`GET /api/audit/events` 入口门禁保留 `@RequirePermission(obj="audit", act="read")`；Controller 内部仅判断 `isAllowed(roles, "audit", "read_raw")` / `isAllowed(roles, "audit", "read_masked")`，代码不出现 `"admin"`/`"operator"`/`"viewer"` 等角色名硬编码。角色与动作的绑定全部下沉到 `policy.csv`。
2. **Casbin 字典扩展**：`audit` 资源允许的 `act` 从 `read、export` 扩展为 `read、read_raw、read_masked、export`。
3. **策略文件外部化**：新增配置 `app.casbin.policy-dir`；为空时回退 classpath 默认资源（保证本地开发与测试可用）；非空时直接读取该目录下的 `model.conf`、`policy.csv`，缺失文件时启动/重载明确失败。Compose 将目录只读挂载到容器。
4. **热加载接口**：新增 `POST /api/admin/casbin/reload`，用 `@RequirePermission(obj="casbin", act="reload")` 限制为 admin，调用 `PermissionService.reload()` 重建 Enforcer 并返回 `policySize`；修改外部 CSV 后无需重启应用。
5. **脱敏复用现有工具**：`AuditMaskingService` 复用 `AuditDetailSanitizer`；detail 严格保留契约 §6.1 白名单键并脱敏敏感值。已有 Keycloak `ipAddress/sessionId/userId` 均不在该白名单中，直接剔除；因此不在响应转换中调用 `IpMasker`，也不新增这些键。

## 契约改动（02b-contract.md）

- §5.1：`audit` 允许的 `act` 增加 `read_raw`、`read_masked`。
- §5.1：新增 `casbin:reload` 管理动作。
- §5.3 `policy.csv`：追加四行：
  ```
  p, admin,    audit,  read_raw
  p, operator, audit,  read_masked
  p, viewer,   audit,  read_masked
  p, admin,    casbin, reload
  ```
- OpenAPI：新增热加载接口及响应结构，`#12` 的 obj/act 枚举同步 Casbin 字典。
- §3 #6：补充说明非 `read_raw` 角色返回的 `clientNet`/`traceId`/`targetId`/`detail` 会脱敏；该接口字段结构不变。
- §6：新增“审计列表按动作脱敏”规则（`client_net`→null、`trace_id`→null、`target_id`→截断前缀、`detail`→保留白名单键并脱敏敏感值）。

## 代码改动清单

### security 模块
- `src/main/resources/casbin/policy.csv`：追加上述四行策略（原始副本）。
- `PermissionService.java`：扩展 `audit` / `casbin` 动作字典；支持空值回退 classpath、外部目录严格加载；新增线程安全替换 Enforcer 的 `reload()`、`getPolicySize()`。
- 新建 `CasbinAdminController.java`：`POST /api/admin/casbin/reload`，用 Casbin 策略限制 admin，返回 `{reloaded, policySize}`。

### audit 模块
- 新建 `AuditMaskingService.java`：以白名单键脱敏 `AuditEventRow`，不依赖 `api` 包，符合 audit 分层规则。
- 修改 `AuditController.listEvents`：在查询数据前按 `read_raw/read_masked` 判定，再返回原始/脱敏/403；不硬编码角色名。

### 配置
- `application.yaml`：新增 `app.casbin.policy-dir: ${CASBIN_POLICY_DIR:}`。
- `docker-compose.yml`：提供只读宿主策略目录挂载；默认仍使用 classpath 策略，设置 `CASBIN_POLICY_DIR=/etc/triagedeck/casbin` 后启用外部策略热加载。
- `docs/api/openapi.yaml` 与生成的前端 schema：记录热加载接口契约。

## 测试计划

- `PermissionServiceTest`：admin 有 `read_raw`，operator/viewer 无 `read_raw` 但有 `read_masked`；无两者 → 403。
- `AuditMaskingServiceTest`：非 raw 视图下 `clientNet`/`traceId` 为 null、`targetId` 截断、`detail` 敏感值处理。
- `AuditControllerTest`：admin 原始视图、operator/viewer 一致的脱敏视图、无读动作时先拒绝再查询。
- `PermissionServiceTest`：外部 CSV 移除 viewer `read_masked` 后调用 reload，权限即时撤销；缺少外部文件时明确失败。
- `CasbinAdminControllerTest`：重载成功返回 policySize，重载失败显式报错，并声明 `casbin:reload` 注解门禁。

## 替代方案

- 方案 A（PermissionService 内部重新复制 classpath 临时文件 + 重建 Enforcer）：被拒绝，因为临时文件副本不会跟随 `src/main/resources` 变化，reload 无法读到外部修改。
- 方案 B（本方案，外部路径直接加载）：策略文件不随 jar 打包，修改后 reload 即生效，符合「改权限不提交代码」的运维要求。

## 后果

- 正：权限变更只改 `policy.csv` + reload，不改代码、不重启；代码按动作分支，新增角色只需改策略文件。
- 负：服务器需维护挂载到容器 `/etc/triagedeck/casbin` 的 `model.conf`、`policy.csv`，并显式配置 `CASBIN_POLICY_DIR`；默认 classpath 回退保持现有部署行为。

## 提交记录

- commit-id：`c3cdf1f7a213373c53d9a7a2f3e9102777255dba`
- 提交信息：`T13(audit): 审计列表按 Casbin 动作脱敏，策略文件外部化并支持热加载`
- 来源：`[ai-generated]`