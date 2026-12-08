# ADR-0028 官网游客登录：独立只读账号 + 独立公共客户端

- 状态：接受，已实施
- 日期：2026-12-08
- 影响：`keycloak` realm/客户端、`docker-compose.yml` 的 keycloak-init 与 app 环境、`security` 的 `/runtime-config.js`、`frontend` 官网与登录引导、`scripts/deploy-server.sh`、`.github/workflows/cd.yml`
- 依赖：ADR-0001（授权在应用内）、ADR-0024（域名入口）、ADR-0027（部署原子替换）

## 背景

官网首页需要「游客登录」：访客点一下就能以只读身份进入控制台，不需要知道任何账号。
现有条件与约束：

1. `viewer` 账号存在，realm 角色 `viewer` 只有 `alert:read`、`audit:read` / `read_masked`、
   `ai:*`、`whoami:read`，没有 `alert:clear`、`weather:configure`、`audit:export`。
2. `triagedeck-spa` 客户端 `directAccessGrantsEnabled=false`，只允许授权码 + PKCE。
3. 任何「点一下自动登录」都要把某个账号的密码交给浏览器，因此它必然不是秘密。
4. 契约里的 US-A5 演示会**临时给 `viewer` 加 `alert:clear`** 验证 Casbin 热更新。
5. 令牌不能放 localStorage / sessionStorage（AGENTS.md §2.1-6）。

## 决策

### 1. 独立的只读账号与客户端

- 新增账号 `guest`，只授 realm 角色 `viewer`；与真人 `viewer` **物理隔离**，
  避免演示临时提权时把写权限暴露给公网。
- 新增公共客户端 `triagedeck-guest`：`directAccessGrantsEnabled=true`，无 secret，
  `standardFlowEnabled=false`，`access.token.lifespan=3600`。
- 密码由 `KC_DEMO_GUEST_PASSWORD` 决定（缺省 `change-me-guest`），属于**公开演示凭据**，
  在 `.env.example` 与部署文档中明确写出。

### 2. 凭据经 `/runtime-config.js` 公开下发

`RuntimeConfigController` 增加 `guest: {clientId, username, password}`，
仅在 `app.guest.enabled=true` 且密码非空时输出。响应保持 `no-store`。
关闭入口只需 `GUEST_ENABLED=false`（按钮隐藏、`?guest=1` 失效）。

### 3. 登录流程放在 app，不在官网

- 官网按钮只跳转 `https://app.kevivian.com/?guest=1&lang=…`。
- app 启动时若 URL 带 `?guest=1`（或本次会话已标记为游客），用独立 `UserManager`
  调密码模式拿到 token，再 `userManager.storeUser(user)` 放进主管理器的**内存**存储；
  后续接口、静默续期与权限判断完全复用现有逻辑。
- 只在 `sessionStorage` 记 `td.guest=1` 这个**非令牌**标记，用于刷新后重新做一次只读登录；
  不存任何 token（遵守 AGENTS.md §2.1-6）。
- 游客退出：清标记 + 清内存用户，回到官网，不走 Keycloak 登出。

### 4. 已存在的 realm 也要补齐

`start-dev --import-realm` 只在 realm 不存在时导入，因此 `keycloak-init` 增加幂等步骤：
`triagedeck-guest` 客户端不存在则创建、存在则更新；`guest` 账号不存在则创建；
随后 `set-password` 并按需补 `viewer` 角色。CD 同时下发
`keycloak/triagedeck-guest-client.patch.json`。

## 契约/代码改动清单

- `keycloak/realm-export.json`：guest 客户端 + guest 用户；`keycloak/triagedeck-guest-client.patch.json`（新增）。
- `docker-compose.yml`：keycloak 传 `KC_DEMO_GUEST_PASSWORD`；keycloak-init 挂载 guest patch 并创建账号；
  app 传 `GUEST_ENABLED` / `GUEST_CLIENT_ID` / `GUEST_USERNAME` / `GUEST_PASSWORD`。
- `app/src/main/resources/application.yaml`：`app.guest.*`。
- `security/.../RuntimeConfigController.java`：下发 guest 配置（+ 单元测试）。
- `frontend/src/auth/{runtimeConfig,guestLogin}.ts`、`App.tsx`、`Topbar.tsx`、
  `landing/{appLink,LandingApp}.tsx`、`landing/index.html`、`landing.css`、
  `vite.config.ts`（dev 注入）、中英文 `landing.ts`。
- `scripts/deploy-server.sh` + `.github/workflows/cd.yml`：下发/备份/回滚 guest patch。
- `.env.example`、`docs/ops/cd-deployment.md`。
- 后端资源服务器与 Casbin 策略无改动：游客令牌就是普通 `viewer` 令牌。

## 测试计划

1. `security` 单元测试：启用且密码非空才输出 `guest`；关闭或空密码时隐藏；密码中的引号被转义。
2. `cd frontend && npm run build` 通过。
3. 本地栈：`./scripts/sync-keycloak-client.sh` 后，打开 `/landing/index.html` 应出现「游客登录」，
   点击进入控制台，`whoami` 返回 viewer 权限；`清除` 按钮不可用。
4. 关闭验证：`GUEST_ENABLED=false` 重启 app 后按钮消失；直接访问 `/?guest=1` 退回正常登录。
5. 刷新页面：游客会话通过 `td.guest` 标记自动重登，不出现 Keycloak 登录页。

## 替代方案

- **复用 viewer 账号**：实现最少，但 US-A5 演示会给 viewer 加 `alert:clear`，届时公网任何人都能清除告警。
- **后端代理 `/api/demo/token`**：密码不出服务端，但 token 仍会发给任何点击者，还要改契约、Casbin 与新增端点，收益不足。
- **把 guest 令牌写 sessionStorage**：会被禁止（AGENTS.md §2.1-6），且 XSS 可直接窃取。

## 后果

- 正面：访客一键只读体验；与真人账号隔离；入口可一个开关关闭；刷新不掉登录。
- 负面：`guest` 密码实质公开，必须永远保持只读；`guest` 的所有操作在审计中都记为 `guest`。
  若将来需要区分游客，可给 guest 单独角色（如 `guest`）并加只读策略。
- 负面：游客令牌 1 小时过期；主 UserManager 的静默续期使用 SPA 客户端，续期会失败并提示重新登录
  （guest 无法自助重登，需回官网再点一次）。这是「不把 token 持久化」的必然取舍。
- 回滚：`GUEST_ENABLED=false` 立即隐藏入口；彻底移除需删除客户端/账号并还原前端提交。

## 提交记录

- `d8749d9` enhance(auth): 官网游客登录使用独立只读账号与客户端 (19) [ai-generated]
