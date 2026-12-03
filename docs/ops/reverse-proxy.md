# 反向代理：单域名 HTTPS 统一入口

> 结论：**浏览器只访问 `https://app.kevivian.com`**，由服务器上的 nginx 把
> `/` 转给 app（8080），把 `/realms/`、`/resources/`、`/admin/` 转给 Keycloak（8081）。
> Compose 里的 `KEYCLOAK_PUBLIC_URL` 必须等于这个域名。
> 更新时间：2026-12-03。

## 1. 为什么需要这一层

OIDC 有三处地址必须一致，否则登录后 401 循环或前端直接报错：

| 地址 | 谁生成 | 取值 |
|---|---|---|
| 浏览器打开的前端地址 | nginx | `https://app.kevivian.com` |
| SPA 的 OIDC authority | `/runtime-config.js` | `https://app.kevivian.com/realms/triagedeck` |
| token 的 `iss` / app 校验的 issuer | `KC_HOSTNAME` 与 `KEYCLOAK_ISSUER_URI` | 同上 |

直接暴露 `http://IP:8081` 会踩两个坑：

1. 浏览器（Chrome/Safari 的 HTTPS-First）会把地址栏的 `http://` 自动升级成
   `https://`，而该端口是明文 HTTP → `ERR_SSL_PROTOCOL_ERROR`。
   服务器上 app 日志里那串 `Invalid character found in method name [0x16 0x03 0x01...]`
   就是 TLS ClientHello 打到了明文端口。
2. 前端在 HTTPS 页面上跳转到 `http://IP:8081` 属于混合内容，部分地区/浏览器直接拦。

用 nginx 做唯一入口后，三处地址同源，CORS、混合内容、协议升级问题一起消失。

## 2. 拓扑

```text
浏览器
  │  https://app.kevivian.com:443（Let's Encrypt 证书）
  ▼
nginx（宿主机）
  ├─ /            → 127.0.0.1:8080  app（Spring Boot + SPA + /api）
  ├─ /realms/     → 127.0.0.1:8081  keycloak（discovery / token / 登录页）
  ├─ /resources/  → 127.0.0.1:8081  keycloak（登录页静态资源）
  └─ /admin/      → 127.0.0.1:8081  keycloak（admin console）

容器内部：app → http://keycloak:8080（读 JWKS，不走公网）
```

Keycloak 用 `KC_PROXY_HEADERS=xforwarded` 读取 `X-Forwarded-Proto/Host`，
但 issuer 以 `KC_HOSTNAME` 为准，所以 `KC_HOSTNAME` 必须是完整公网地址。

## 3. 仓库里的文件

| 文件 | 服务器落点 |
|---|---|
| [`deploy/nginx/triagedeck.conf`](../deploy/nginx/triagedeck.conf) | `/etc/nginx/sites-available/triagedeck` → `sites-enabled/` |
| [`deploy/nginx/triagedeck-proxy.conf`](../deploy/nginx/triagedeck-proxy.conf) | `/etc/nginx/snippets/triagedeck-proxy.conf` |
| [`scripts/install-reverse-proxy.sh`](../scripts/install-reverse-proxy.sh) | 安装脚本（幂等） |

## 4. 首次部署顺序

前提：域名 A 记录指向服务器公网 IP；腾讯云安全组放行 **80/TCP、443/TCP**；
仓库已 checkout 到 `/opt/triagedeck`。

```bash
cd /opt/triagedeck

# 1) 先让栈跑起来（nginx 要连 127.0.0.1:8080 / 8081）
sudo docker compose -f compose.server.yml up -d --wait --wait-timeout 420

# 2) 安装 nginx 入口（首次会申请证书）
sudo ./scripts/install-reverse-proxy.sh --domain app.kevivian.com --email you@example.com --prune-legacy

# 3) 让 Keycloak / app 的公网地址与 nginx 一致
sudo sed -i \
  -e 's|^KEYCLOAK_PUBLIC_URL=.*|KEYCLOAK_PUBLIC_URL=https://app.kevivian.com|' \
  -e 's|^KEYCLOAK_ISSUER_URI=.*|KEYCLOAK_ISSUER_URI=https://app.kevivian.com/realms/triagedeck|' \
  .env

# 4) 重建（KC_HOSTNAME 与 issuer 都是容器环境变量，必须重建而非 restart）
sudo docker compose -f compose.server.yml up -d --wait --wait-timeout 300 keycloak app
```

日常更新 nginx 配置（例如仓库改了模板）：

```bash
cd /opt/triagedeck && git pull   # 或由 CI 下发
sudo ./scripts/install-reverse-proxy.sh          # 证书已存在时不会重复申请
```

### 4.1 服务器上的 `/opt/triagedeck` 怎么保持与 main 一致

`/opt/triagedeck` 是**运行目录**，不是开发目录：CD 只下发 `docker-compose.yml` /
`compose.server.yml`（属主 `deploy`），不会移动 git HEAD，所以每次 CD 后 HEAD 会落后于 `main`。
一条命令对齐（只动 git，不碰 `.env` 和容器）：

```bash
cd /opt/triagedeck
./scripts/sync-server-repo.sh
```

脚本等价于 `git fetch origin main && git merge --ff-only origin/main`，并保证当前分支是
`main`、跟踪 `origin/main`。若报「快进失败」，通常是 CD 刚写过 compose 文件（属主 deploy），
等部署完成后再跑一次。

只更新运维资产（不移动 HEAD 时）：

```bash
cd /opt/triagedeck
git fetch origin main
git checkout origin/main -- deploy/nginx scripts/install-reverse-proxy.sh
chmod +x scripts/install-reverse-proxy.sh
sudo ./scripts/install-reverse-proxy.sh --prune-legacy   # 只有 nginx 模板变了才需要跑
```

`docker-compose.yml` 与 `compose.server.yml` 永远由 CD（或 `deploy-server.sh`）下发，
不要手工 `git checkout` 它们，否则会与 CD 的回滚快照不一致。

## 5. 验证清单

在服务器上执行（`--resolve` 绕过可能的本地 DNS/代理干扰，直连 nginx）：

```bash
DOMAIN=app.kevivian.com
curl -sSk --resolve $DOMAIN:443:127.0.0.1 https://$DOMAIN/actuator/health
curl -sSk --resolve $DOMAIN:443:127.0.0.1 https://$DOMAIN/runtime-config.js
curl -sSk --resolve $DOMAIN:443:127.0.0.1 \
  https://$DOMAIN/realms/triagedeck/.well-known/openid-configuration \
  | python3 -c 'import sys,json;print(json.load(sys.stdin)["issuer"])'
```

期望（2026-12-03 实测通过）：

| 检查 | 期望 |
|---|---|
| `/actuator/health` | `200`，`{"status":"UP"}` |
| `/runtime-config.js` | `{"keycloakUrl":"https://app.kevivian.com"}` |
| discovery `issuer` | `https://app.kevivian.com/realms/triagedeck` |
| 登录页 `.../protocol/openid-connect/auth?...` | `200`，`Sign in to triagedeck`，表单 action 同源 |
| `/resources/...` 静态资源 | `200` |
| token 端 `POST /realms/triagedeck/protocol/openid-connect/token` | 缺参数返回 `400 invalid_request`（说明代理通） |

浏览器验收：打开 `https://app.kevivian.com` → 登录 → 刷新 → 退出。
用 `admin / $KC_DEMO_ADMIN_PASSWORD`（见 `/opt/triagedeck/.env`）。

## 6. 常见问题

| 现象 | 原因 / 处理 |
|---|---|
| 浏览器报 `ERR_SSL_PROTOCOL_ERROR`，访问的是 `IP:8081` | 该端口是明文 HTTP，不要用它；统一走 `https://app.kevivian.com` |
| `http://IP:8081` 的 discovery 返回 `https://app.kevivian.com` issuer | 正常，`KC_HOSTNAME` 固定为公网域名 |
| 登录后 401 循环 | `KC_HOSTNAME` 与 `KEYCLOAK_ISSUER_URI` 不一致；两者都由 `.env` 的 `KEYCLOAK_PUBLIC_URL` 派生，改完要 `up -d` 重建 keycloak 与 app |
| `502 Bad Gateway` | 8080/8081 没监听；`docker compose -f compose.server.yml ps` 检查健康 |
| 证书申请失败 | 域名未解析到本机、安全组未放行 80、或 `/.well-known/acme-challenge/` 未指到 `/var/www/certbot` |
| 续期 | certbot 默认 systemd timer；`sudo certbot renew --dry-run` 自检，reload 由 `--deploy-hook` 或 timer 处理 |
| 想临时回到 IP 直连 | 栈本身监听 `0.0.0.0:8080/8081`；浏览器用 `http://1.15.146.245:8080`（登录会跳 `http://1.15.146.245:8081`，需 `.env` 把 `KEYCLOAK_PUBLIC_URL` 改回 IP 并重建）。仅作应急，口令明文传输。 |

## 7. 安全建议（可选收紧）

nginx 就绪后，app / keycloak 不必再对公网监听：

```bash
cd /opt/triagedeck
sudo sed -i -e 's|^TRIAGEDECK_APP_HOST_BIND=.*|TRIAGEDECK_APP_HOST_BIND=127.0.0.1|' \
             -e 's|^TRIAGEDECK_KEYCLOAK_HOST_BIND=.*|TRIAGEDECK_KEYCLOAK_HOST_BIND=127.0.0.1|' .env
sudo docker compose -f compose.server.yml up -d --wait
```

CD 的健康检查走 `127.0.0.1:8080`，收紧后仍然通过。

## 8. 变更记录

| 日期 | 变更 |
|---|---|
| 2026-12-03 | 新建。服务器已落地 nginx + Let's Encrypt，`KEYCLOAK_PUBLIC_URL` 切到 `https://app.kevivian.com`，登录链路实测通过 |
