# ADR-0080 本地前端连接服务器后端调试

- 状态：已实施
- 日期：2026-12-17
- 影响：`frontend/vite.config.ts`、`frontend/package.json`、`frontend/.env.example`、`README.md`

## 背景

调试前端页面时需要本地 Vite 热更新，同时访问服务器上的真实后端数据，避免每次改动都构建镜像并部署。前端所有接口使用相对路径 `/api`，OIDC 地址运行期从 `/runtime-config.js` 读取；服务器上的 `triagedeck-spa` 客户端已允许 `http://localhost:5173/5174` 的回调地址与 webOrigins。

## 决策

1. 在 `frontend/vite.config.ts` 增加可选环境变量 `VITE_DEV_BACKEND`：
   - 未设置时保持原行为：`/api` → `http://localhost:8080`，本地插件提供 `/runtime-config.js`。
   - 设置后把 `/api` 与 `/runtime-config.js` 代理到该地址并关闭本地运行期配置插件，使 OIDC authority 与服务端 issuer 一致，浏览器侧请求仍为同源。
2. 增加 `npm run dev:server` 脚本，默认指向 `https://app.kevivian.com`。
3. 在 `.env.example` 与 README 说明用法、端口限制与线上写操作风险。

## 契约/代码改动清单

- `frontend/vite.config.ts`：支持 `VITE_DEV_BACKEND` 条件代理与插件开关。
- `frontend/package.json`：新增 `dev:server` 脚本。
- `frontend/.env.example`、`README.md`：补充配置与调试说明。

## 测试计划

- `cd frontend && npm run typecheck`（已通过）。
- 启动 `npm run dev:server`，验证 `/runtime-config.js` 返回服务器配置、`/api/whoami` 可经代理到达服务器。
- 浏览器访问 `http://localhost:5173` 登录并确认 401 循环不存在。

## 替代方案

- 直接在 Vite 中硬编码线上地址：会污染默认本地开发行为，不采用。
- 使用 SSH 隧道转发 8080/8081：仍需处理 issuer 与 OIDC 公网地址，且服务器端口只绑回环；当前方案无需额外隧道。
- 修改后端增加 CORS 放行：前端走 Vite 代理后浏览器仍同源，无需扩大后端 CORS 面。

## 后果

- 正面：本地热更新调试线上真实后端，且不改变默认本地栈行为。
- 负面：设置 `VITE_DEV_BACKEND` 后写操作会真实影响线上数据；需提醒使用者。服务器 Keycloak 客户端需保留 `localhost:5173/5174` 回调配置。

## 提交记录

- commit-id：`8d55736`
- 提交信息：`chore(frontend): 支持本地前端连接服务器后端调试 [ai-generated]`
