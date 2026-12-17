# ADR-0081 本地学习中心根路径 dev 入口

- 状态：已实施
- 日期：2026-12-17
- 影响：`frontend/vite.config.ts`、`frontend/package.json`、`frontend/src/learn/userManager.ts`、`frontend/src/learn/LearnApp.tsx`、`frontend/.env.example`、`README.md`

## 背景

ADR-0080 的 `dev:server` 在 `http://localhost:5173/` 根路径服务控制台，对应生产 `app.kevivian.com`。学习中心生产在 `learn.kevivian.com` 根路径 `/`（nginx 把 `/` 反代到 `/learn/index.html`），本地 5173 根路径已被控制台占用，只能访问 `http://localhost:5173/learn/index.html`；且登录回调后 `replaceState("/")` 会跳到控制台路径，刷新后无法留在学习中心，无法在本地以根路径调试 `learn.kevivian.com` 的前端改动。

## 决策

1. 新增 `npm run dev:learn`：`VITE_DEV_BACKEND=https://app.kevivian.com VITE_DEV_LEARN_ROOT=true vite --port 5174 --strictPort`，在 `http://localhost:5174/` 根路径模拟 `https://learn.kevivian.com/`。
2. `frontend/vite.config.ts` 支持 `VITE_DEV_LEARN_ROOT=true`：dev 中间件把 `/` 与 `/callback` 改写到 `learn/index.html`；`/api`、`/runtime-config.js` 继续代理到 `VITE_DEV_BACKEND`；原有 5173 控制台入口与 `/learn/callback` 改写保留。
3. `frontend/src/learn/userManager.ts`：
   - `LEARN_CALLBACK_PATH` 在根模式下用 `/callback`（服务器 Keycloak 客户端已放行 `http://localhost:5174/callback`；`http://localhost:5174/learn/callback` 测试返回 400）。
   - 导出 `LEARN_HOME_PATH`：根模式与生产为 `/`，本地 5173 路径模式为 `/learn/index.html`，供登录后 `replaceState` 与退出兜底使用。
4. 生产构建中 `import.meta.env.DEV` 为 false，回调路径与入口路径仍分别为 `/learn/callback` 与 `/`，行为不变。

## 契约/代码改动清单

- `frontend/vite.config.ts`：新增 `VITE_DEV_LEARN_ROOT` 中间件改写。
- `frontend/package.json`：新增 `dev:learn` 脚本。
- `frontend/src/learn/userManager.ts`：根模式回调路径与 `LEARN_HOME_PATH`。
- `frontend/src/learn/LearnApp.tsx`：回调后回跳使用 `LEARN_HOME_PATH`。
- `frontend/.env.example`、`README.md`：补充用法与配置说明。

## 后续修复：本地登录误报「登录失败」（2026-12-17）

- 现象：本地 `localhost:5174` 完成 Keycloak 登录后显示「登录失败：请返回官网重新进入学习中心，或检查账号是否已获得 learner 角色」。
- 根因：Vite dev 下 React StrictMode 会执行两次 effect，`LearnApp` 两次并发调用 `signinRedirectCallback()`，两次都读到同一个授权码并向 Keycloak 重复兑换；第二次返回 `invalid_grant: Code not valid`，异常被捕获后置 `authError`。生产构建 effect 只执行一次，所以线上不受影响。
- 修复：`userManager.ts` 新增 `completeLearnSigninCallback()`，用模块级 Promise 共享同一次回调处理与 `replaceState`；`LearnApp.tsx` 改为等待该 Promise。

## 测试计划

- `cd frontend && npm run typecheck`（已通过）。
- 启动 `npm run dev:learn`，验证 `http://localhost:5174/` 与 `/callback` 返回学习中心 HTML，`/runtime-config.js` 返回服务器配置，`/api/learn/profile` 经代理到达服务器并返回 401 JSON（已通过）；`npm run build` 通过。
- 验证 `npm run dev` / `dev:server` 的 5173 控制台入口不受影响。

## 替代方案

- 继续使用 `http://localhost:5173/learn/index.html`：根路径被控制台占用，登录后回跳与刷新体验与生产子域不一致。
- 修改服务器 Keycloak 放行 `http://localhost:5174/learn/callback`：需要改服务器配置，现有 `/callback` 已满足，不采用。
- 通过 `/etc/hosts` 把 `learn.kevivian.com` 指向本机并跑 HTTPS：证书与 443 端口复杂，且易误操作线上，不采用。

## 后果

- 正面：本地可在 5174 根路径完整调试学习中心，连接服务器真实后端，两个入口互不干扰。
- 负面：需要额外启动一个 dev 进程并占用 5174 端口；使用 `VITE_DEV_BACKEND` 时写操作会落到线上数据。

## 提交记录

- commit-id：`1209b85`
- 提交信息：`chore(frontend): 新增学习中心本地根路径调试入口 [ai-generated]`
- 后续修复 commit-id：`d299010`
- 后续修复提交信息：`fix(learn): 修复本地 dev StrictMode 重复兑换授权码导致登录失败 [ai-generated]`
