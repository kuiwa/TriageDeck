# 0024: 域名为主入口（IP 入口只做 301 跳转）

## 状态
已接受（部分取代 [0023](./0023-nginx-ip-direct-entry.md)）

## 背景

`kevivian.com` 备案通过后，两个入口暴露出不同的问题：

1. **`https://kevivian.com` 证书不匹配**。服务器 443 上只有 `server_name app.kevivian.com` 一个
   server 块、也只有 `app.kevivian.com` 一条 Let's Encrypt lineage。`kevivian.com` /
   `www.kevivian.com` 的 HTTPS 请求落到 app 的证书 → 浏览器报
   `ERR_CERT_COMMON_NAME_INVALID`。仓库里的 `deploy/nginx/triagedeck-landing.conf`
   （官网站点）从未安装。同一时刻 `http://kevivian.com/` 命中的是 IP 站点的
   `default_server`，返回控制台 SPA 而不是官网。
2. **IP 入口登录失败**。`KC_HOSTNAME` 固定为 `https://app.kevivian.com`，discovery 的
   `authorization_endpoint` 永远是域名；live realm 的 `triagedeck-spa` 又缺少
   `http://1.15.146.245/callback`（`start-dev --import-realm` 只在 realm 不存在时导入，
   不会更新已有 realm），实测返回 400 `Invalid parameter: redirect_uri`。前端另有
   「IP 直连」特判，把 authority 拼成 `http://1.15.146.245//realms/...`（多一个斜杠），
   并且会把 `https://kevivian.com` 也误判成 IP 直连。

## 决策

**备案通过后只保留域名入口，IP 入口降级为 301 跳转。**

| 入口 | 行为 |
|---|---|
| `https://kevivian.com` / `https://www.kevivian.com` | 官网（landing），`www` 301 到 apex |
| `https://app.kevivian.com` | 控制台（OIDC authority 与 redirect_uri 都同源） |
| `http://<服务器IP>/`（含旧书签里的 `/realms|/resources|/admin`） | 301 到 `https://app.kevivian.com` |
| `http://<服务器IP>:8080` / `:8081` | 不再对外暴露（宿主绑定收紧为 `127.0.0.1`） |

配套决定：

1. `KC_HOSTNAME` 继续固定为 `https://app.kevivian.com`，**不引入**动态 hostname、多 issuer
   白名单、realm 端口 80 回调。理由：IP 入口不再终止 OIDC，token 的 `iss` 恒等于
   后端 `KEYCLOAK_ISSUER_URI`，401 循环没有产生条件；同时避免登录口令明文过公网。
2. 前端删除全部「IP 直连」特判：`runtimeConfig.ts` 只按「运行期下发 → 构建期 → localhost」
   解析 authority，`appLink.ts` 只按「VITE_APP_URL → DEV 同源 → `https://app.kevivian.com`」
   解析官网登录入口。这同时修掉了双斜杠和「apex 域名被误判」。
3. 登录「重新登录」按钮在 `signinRedirect()` 前先 `clearStaleState()`：上一次失败残留的
   signin state 会让重试直接抛错并被吞掉，表现为「点了没反应」。
4. realm 客户端配置改为**配置文件 + 显式幂等同步**：`keycloak/triagedeck-spa-client.patch.json`
   是 `triagedeck-spa` 的 `redirectUris` / `webOrigins` / `attributes`（PKCE、post-logout）
   唯一副本，由 `keycloak-init` 一次性容器用 kcadm 覆盖。`--import-realm` 不更新已有 realm，
   这是「改了配置文件却没生效」的根因。

## 契约/代码改动清单

- `deploy/nginx/triagedeck-ip.conf`：改为纯跳转站点（`listen 80 default_server` → 301）
- `deploy/nginx/triagedeck-landing.conf`：安装为 `kevivian.com` / `www.kevivian.com` 的 443 站点
- `scripts/install-reverse-proxy.sh`：新增 `--ip-entry` / `--no-ip-entry`
- `frontend/src/auth/runtimeConfig.ts`、`frontend/src/landing/appLink.ts`：删除 IP 特判
- `frontend/src/App.tsx`：重试前 `clearStaleState()`
- `docker-compose.yml` + `keycloak/triagedeck-spa-client.patch.json` + `scripts/sync-keycloak-client.sh`：
  客户端配置幂等同步（`profiles: ["init"]`，避免 `up --wait` 把一次性容器退出判为失败）
- `compose.server.yml`：`TRIAGEDECK_APP_HOST_BIND` / `TRIAGEDECK_KEYCLOAK_HOST_BIND` 默认 `127.0.0.1`
- `scripts/deploy-server.sh`：部署后执行 `keycloak-init`；公共探测域名由不存在的
  `auth.kevivian.com` 改为 `app.kevivian.com`

## 服务器操作（一次性）

```bash
sudo certbot certonly --webroot -w /var/www/certbot \
  -d kevivian.com -d www.kevivian.com \
  --email bj_wangkui@126.com --agree-tos --non-interactive
cd /opt/triagedeck && sudo ./scripts/install-reverse-proxy.sh --domain app.kevivian.com \
  --landing-domain kevivian.com --ip-entry
sudo nginx -t && sudo systemctl reload nginx
```

证书续期：`certbot.timer` 已由发行版安装，续期后 `--deploy-hook` 会自动 reload nginx；
可手工验证 `sudo certbot renew --dry-run`。

## 验证

- `https://kevivian.com` 无证书告警，返回官网首页；`https://www.kevivian.com` 301 到 apex
- `http://<IP>/` 301 到 `https://app.kevivian.com/`
- `https://app.kevivian.com/realms/triagedeck/.well-known/openid-configuration` 的
  `issuer` 与 app 的 `KEYCLOAK_ISSUER_URI` 逐字一致
- `ss -ltn` 显示 8080 / 8081 只监听 `127.0.0.1`
- 浏览器：官网点登录 → 控制台登录成功 → `/api/whoami` 200 → 登出回到控制台根路径不报错

## 后果

- 正面：两个域名都有有效证书；登录链路只有一条（同源），不再有 issuer 分叉；
  不再有明文 HTTP 登录；8080/8081 不再暴露公网。
- 负面：域名入口是单点。若域名再次不可用，只能临时把 `.env` 的
  `TRIAGEDECK_APP_HOST_BIND` / `TRIAGEDECK_KEYCLOAK_HOST_BIND` 改回 `0.0.0.0` 并用
  `http://<IP>:8080` 应急（此时 `KEYCLOAK_PUBLIC_URL` 也要临时改为该 IP origin，
  否则 issuer 不一致会 401）。这正是 0023 应急方案的回归路径。
- `keycloak/realm-export.json` 里仍保留 `http://1.15.146.245*` 条目（与 patch 文件一致）；
  在 IP 入口只做跳转、8080/8081 不暴露的前提下不可达，保留是为了应急回退时无需再改配置。

## 补记：首次 CD 发布失败（2026-12-08）

合并后的首个 CD 在 `install keycloak/triagedeck-spa-client.patch.json` 处失败：
`/opt/triagedeck/keycloak/` 是别人 `git clone` 留下的 `ubuntu:ubuntu 755`，部署用户
`deploy` 只能写组为 `deploy` 的父目录，无法写入该子目录。此时两个 Compose 文件已被替换，
只是尚未重建容器，失败信息也只有一行 `Permission denied`，看不出该改哪。

- 服务器一次性修复：`sudo chown ubuntu:deploy /opt/triagedeck/keycloak && sudo chmod 2775 /opt/triagedeck/keycloak`
  （`setgid` 让之后新建的文件继续继承 `deploy` 组）。
- 脚本加固：`deploy-server.sh` 在**任何写入之前**校验 `docker-compose.yml`、`compose.server.yml`、
  `keycloak/triagedeck-spa-client.patch.json`、`.env` 所在目录与文件的可写性，不满足时打印
  `sudo chown … && sudo chmod 2775 …` 后退出，不再留下半更新的部署目录。
- 文档：`docs/ops/cd-deployment.md` 的启动前确认清单补上该权限要求与修复命令。
