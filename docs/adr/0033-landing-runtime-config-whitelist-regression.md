# ADR-0033 官网游客登录按钮消失：根域运行期配置白名单回归修复

- 状态：已实施（仓库侧；服务器需重装 nginx site，见 §部署）
- 日期：2026-12-09
- 影响：`deploy/nginx/triagedeck-landing.conf`、`docs/ops/reverse-proxy.md`
- 依赖：ADR-0024（域名为主入口）、ADR-0028（游客只读登录）、ADR-0032（游客凭据未配置即关闭）

## 背景

线上 `https://kevivian.com`（官网首页）的「游客登录」按钮再次消失。

按钮的显示条件在 `frontend/src/landing/appLink.ts` 的 `guestLoginAvailable()`：
`window.__TD_CONFIG__.guest` 必须同时有 `username` 与 `password`。
`window.__TD_CONFIG__` 由首页 html 里的 `<script src="/runtime-config.js">` 注入，
根域与 `app.kevivian.com` 不同源，因此根域自己必须能取到这份配置。

实测（2026-12-09 22:1x）：

```bash
curl -s https://app.kevivian.com/runtime-config.js
# window.__TD_CONFIG__ = {"keycloakUrl":"https://app.kevivian.com","homeUrl":"https://kevivian.com",
#   "guest":{"clientId":"triagedeck-guest","username":"guest","password":"change-me-guest"}};

curl -s https://kevivian.com/runtime-config.js
# 404 Not Found / nginx/1.24.0 (Ubuntu)
```

即后端与 compose 注入都正常，唯一故障点是根域 nginx 的白名单里没有 `/runtime-config.js`，
请求落到 `location / { return 404; }`，脚本加载失败，前端 `__TD_CONFIG__` 为空，按钮被隐藏。

历史原因：同一处修复曾在分支 `bugfix_2353_runtime_config_error`（commit `f331cc1`）做过，
并写了「ADR-0029 官网运行期配置白名单」。但该分支没有合并进 main；
而 main 上的 ADR-0029 已被「控制台返回首页入口」占用同一编号，两份 0029 并存导致回归被掩盖。
本次把这条配置补回主线，并用新编号记录。

## 决策

### 1. 根域白名单显式放行 `/runtime-config.js`

```nginx
location = /runtime-config.js {
    proxy_pass http://127.0.0.1:8080;
    include /etc/nginx/snippets/triagedeck-proxy.conf;
}
```

- 用 `=` 精确匹配，不放开通配，`/api`、`/realms` 等仍 404（维持「根域只暴露公开页面」的边界）。
- 内容本身是公开信息（Keycloak 根地址 + 只读游客凭据），在 `app.kevivian.com` 上本来就是匿名可读，
  放行不增加新的暴露面，也不再需要 CORS。

### 2. 不改前端加载逻辑

不把 `<script src>` 改成绝对地址 `https://app.kevivian.com/runtime-config.js`：
根域与本地开发（Vite dev server 同源）共用同一份 html，绝对地址会把本地栈绑到线上域名；
且「根域只走白名单」是既有安全边界，不应为一个脚本改成跨源依赖。

### 3. 把这条检查写进验证清单

`docs/ops/reverse-proxy.md` §2 拓扑补上 `/runtime-config.js`，§5.1 增加 curl 与期望行
（`200` 且内容以 `window.__TD_CONFIG__ = ` 开头，启用游客时含 `"guest":{...}`），
并在同一张表里写清「取到 404 时按钮必然消失」，让下次回归在巡检阶段就暴露。

## 契约 / 代码改动清单

| 文件 | 改动 |
|---|---|
| `deploy/nginx/triagedeck-landing.conf` | 新增 `location = /runtime-config.js` 反代；头注释补一行路由说明 |
| `docs/ops/reverse-proxy.md` | §2 拓扑加 `/runtime-config.js`；§5.1 curl 与期望表加运行期配置、游客按钮两行 |
| `docs/adr/0033-landing-runtime-config-whitelist-regression.md` | 本文件 |

契约（`docs/02b-contract.md`）、数据库、后端代码、前端代码均无改动。

## 测试计划

1. 语法：容器内 `nginx -t`（本机无 nginx/Docker daemon，作为部署前人工步骤）。
2. 线上抽查（安装 site 后）：
   ```bash
   curl -s https://kevivian.com/runtime-config.js          # 期望 window.__TD_CONFIG__ = {...}
   curl -s -o /dev/null -w '%{http_code}\n' https://kevivian.com/api/whoami   # 期望 404
   ```
3. 浏览器验收：打开 `https://kevivian.com` → 「游客登录」可见 → 点击进入
   `https://app.kevivian.com/?guest=1` 的只读会话（能看告警/审计/AI，不能清除或改配置）。
4. 回归边界：`https://kevivian.com/realms/...`、`/api/...` 仍为 `404`。

## 替代方案

- **前端跨源加载 `app.kevivian.com/runtime-config.js`**：免去 nginx 放行，但把官网绑到线上域名，
  本地开发与根域白名单语义都被破坏，拒绝。
- **把 `runtime-config.js` 内联进首页 html**：需要构建期或 nginx 改写，且配置随部署变化（issuer/游客口令），
  静态文件会被缓存，违背控制器的 `no-store`，拒绝。
- **不加白名单，改为按钮常显、点击后再取配置**：仍然要跨源取配置，问题后移且体验更差，拒绝。

## 后果

- 正面：官网游客入口恢复；根域白名单与文档、验证清单三者一致；回归点有据可查（本 ADR）。
- 负面：根域多一条精确放行的匿名端点（内容为公开信息，可接受）；服务器不重装 site 则修复不生效。
- 未处理：`/favicon.svg` 在 main 上仍不存在（`frontend/public/favicon.svg` 只在该未合并分支里），
  `/favicon.ico` 反代到 app 仍是 404，属独立问题，不在本次范围。

## 部署（必须人工执行）

仓库改的是模板，服务器上 `/etc/nginx/sites-available/triagedeck-landing` 不会自动更新：

```bash
sudo ./scripts/install-reverse-proxy.sh --landing-domain kevivian.com
```

脚本幂等，会重装 site 并 `nginx -t` 后 reload；执行完按 §测试计划 的 curl 复核。

## 提交记录

- commit-id：`ea24451`
- 提交信息：`T-OPS-12(ops): 恢复根域 /runtime-config.js 白名单，修复游客登录按钮消失 [ai-generated]`
