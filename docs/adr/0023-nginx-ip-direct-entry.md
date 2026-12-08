# 0023: Nginx IP 直连入口（未备案期间应急）

## 状态
已被 [0024](./0024-domain-first-entry.md) 部分取代（2026-12-08）

> `kevivian.com` 备案通过后，IP 入口不再终止 OIDC，只做 301 跳转到域名入口：
> `deploy/nginx/triagedeck-ip.conf` 已改为纯跳转站点，前端 `runtimeConfig.ts` / `appLink.ts`
> 里的「IP 直连」特判已删除，`compose.server.yml` 的 8080 / 8081 默认只绑定 `127.0.0.1`。
> 本文保留作为应急回退方案（域名再次不可用时按本文恢复）。

## 背景
用户通过服务器 IP 直连落地页 `http://1.15.146.245:8080/landing/index.html` 点击登录，前端把 OIDC authority 指向 `http://1.15.146.245:8080/realms/triagedeck`，但 app 的 8080 端口不代理 `/realms/`，只有 nginx 层才把 `/realms/`、`/resources/`、`/admin/` 转发给 Keycloak:8081。Spring Security 的 `anyRequest().authenticated()` 拦截了 app:8080 上的 `/realms/`，返回 401，导致登录失败。

域名访问 `https://app.kevivian.com` 不受此影响，因为 nginx 已把 `/realms/` 代理到 Keycloak。但 `app.kevivian.com` 是未备案域名，腾讯云按 SNI 拦截 HTTPS（Connection reset），用户只能靠 IP 直连。

## 决策
采用 **方案 B：Nginx 反向代理**。在服务器 nginx 上新增一个 `default_server` 站点（监听 80），专门处理 IP 直连请求（Host 不匹配任何已配置域名时命中）。`/realms/`、`/resources/`、`/admin/` 代理到 Keycloak:8081，`/` 代理到 app:8080。`X-Forwarded-Proto` 显式设为 `http`，避免 Keycloak 生成错误的 issuer。

前端 `appLink.ts` 保留 IP 直连登录入口（指回当前 origin，经由 nginx 处理）；`runtimeConfig.ts` 重新加入 IP 直连的 authority 特判，IP 直连时 authority 使用当前 origin（由 nginx 代理 `/realms/` → keycloak:8081），避免 OIDC 请求落到未备案域名被 SNI 拦截。

Keycloak realm 配置（`keycloak/realm-export.json`）：为 `triagedeck-spa` 补录端口 80 的回调与源，IP 直连通过 `http://1.15.146.245/`（端口 80）访问时，`redirect_uri` 为 `http://1.15.146.245/callback`，需在 realm 中合法：
- `redirectUris` 新增 `http://1.15.146.245/callback`
- `webOrigins` 新增 `http://1.15.146.245`
- `post.logout.redirect.uris` 新增 `http://1.15.146.245/*`

## 契约/代码改动清单

### 1. 新增 nginx 配置模板（仓库）
- `deploy/nginx/triagedeck-ip.conf`：IP 直连入口 nginx 配置模板（监听 80 `default_server`，`/realms/`→8081，`/`→8080）

### 2. 前端代码（仓库）
- `frontend/src/auth/runtimeConfig.ts`：重新加入 IP 直连的 authority 特判，IP 直连时 authority 使用当前 origin；否则按原有顺序（运行期注入 → 构建期变量 → 默认 localhost）
- `frontend/src/App.tsx`：`redirectToLogin()` 新增 `force` 参数，登录「重试」按钮使用 `force=true`，避免首次失败后重复点击无反应
- `frontend/src/landing/appLink.ts`：保留 `isIpDirectOrigin`，IP 直连时登录入口使用当前 origin

### 3. 服务器运维（不在仓库，由部署人员在服务器执行）
- `/etc/nginx/sites-available/triagedeck-ip`：从模板渲染后的站点配置（`deploy/nginx/triagedeck-ip.conf` 部署后拷贝）
- `sudo ln -sfn /etc/nginx/sites-available/triagedeck-ip /etc/nginx/sites-enabled/triagedeck-ip`
- `sudo nginx -t && sudo systemctl reload nginx`
- 重建 Keycloak 容器（使 realm-export.json 的端口 80 条目生效到 live realm）：`sudo docker compose -f compose.server.yml up -d --wait keycloak`
- 重新部署 app（使前端改动生效）：`sudo docker compose -f compose.server.yml up -d --wait app`
- 用户访问地址改为 `http://1.15.146.245/`（端口 80，默认 HTTP）

## 测试计划
1. 服务器上 `curl -I http://1.15.146.245/realms/triagedeck/.well-known/openid-configuration` 期望 200（被 nginx 代理到 Keycloak，不再 401）
2. 浏览器打开 `http://1.15.146.245/landing/index.html`，点击登录，期望跳转到 Keycloak 登录页并能完成 OIDC 授权码流程
3. 域名访问 `https://app.kevivian.com` 登录链路不受影响（回归测试）
4. `default_server` 不抢占已配置域名：`curl -I -H 'Host: app.kevivian.com' http://1.15.146.245/` 期望继续命中 `app.kevivian.com` 站点（301 → HTTPS）

## 替代方案
方案 A：前端自适应。在 `runtimeConfig.ts` 中让 IP 直连时 authority 直接指向 Keycloak 外部端口 `http://<ip>:8081`。缺点：前端需知道 Keycloak 端口（较脆弱）、Keycloak 8081 需对外暴露、IP 直连明文传口令。已放弃，因架构上应由 nginx 统一处理 `/realms/` 代理。

## 后果
- 正面：IP 直连登录链路恢复正常；前端代码无需关心 Keycloak 端口；Keycloak 8081 可绑定到 `127.0.0.1`，不直接暴露公网（更安全）；与现有 `app.kevivian.com` nginx 站点不冲突（`default_server` 只命中未匹配域名的请求）。
- 负面：需要在服务器上新增 nginx 站点并 reload；用户访问地址从 `:8080` 变为 `:80`；IP 直连仍是明文 HTTP，登录口令明文传输（已知风险，仅作未备案期间的应急入口）；备案完成后可保留或移除该站点。

## 提交记录
commit-id: `66b0c88`
提交信息：`fix(auth): 修复 IP 直连登录链路（OIDC authority 回落当前 origin + redirectUri 补端口 80 + 登录重试强制发起）[ai-generated]`