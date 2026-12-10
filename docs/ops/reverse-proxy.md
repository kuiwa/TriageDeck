# 反向代理：HTTPS 统一入口（控制台 + 官网首页）

> 结论：由服务器上的 nginx 终结 TLS，对外提供两个域名：
>
> - `https://app.kevivian.com` → app（8080）：`/` 是控制台 SPA 与 `/api`，
>   `/realms/`、`/resources/` 转给 Keycloak（8081）；`/admin/` 受访问控制保护
>   （Basic Auth 或 `deny all`，见 §2.2）；
> - `https://kevivian.com` → 同一个 app 里的**官网首页**（`/landing/index.html` 与 `/assets/`），
>   `www.kevivian.com` 301 到根域，根域只暴露公开页面白名单。
>
> Compose 里的 `KEYCLOAK_PUBLIC_URL` 必须等于 `https://app.kevivian.com`。
> `kevivian.com` 备案已通过（2026-12-08），官网与控制台都用域名访问；
> 用 IP 访问会被 301 到 `https://app.kevivian.com`，见 §2.1 与 ADR-0024。
> 直接用 IP 打 443（SNI 不匹配）会在 TLS 握手被拒，见 §2.3 与 ADR-0030。
> 更新时间：2026-12-09。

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
  └─ /admin/      → 127.0.0.1:8081  keycloak（admin console，需先过 nginx 访问控制）

容器内部：app → http://keycloak:8080（读 JWKS，不走公网）
```

官网首页单独一个 site，它复用同一个 app 容器的静态资源，不引入第二个后端：

```text
浏览器
  │  https://kevivian.com:443（Let's Encrypt 证书，SAN 含 www）
  ▼
nginx（宿主机）
  ├─ /                     → 127.0.0.1:8080/landing/index.html
  ├─ /assets/              → 127.0.0.1:8080（Vite 产物，与控制台共用）
  ├─ /runtime-config.js    → 127.0.0.1:8080（首页据此显示「游客登录」）
  ├─ /api/site/visits      → 127.0.0.1:8080（官网访问计数，匿名；ADR-0034）
  ├─ /favicon.ico          → 127.0.0.1:8080
  └─ 其它路径               → 404（白名单，避免把 /api、/realms 暴露到根域）

www.kevivian.com           → 301 https://kevivian.com
```

### 2.1 IP 入口只做跳转

`deploy/nginx/triagedeck-ip.conf` 是 `listen 80 default_server` 的兜底站点：只服务「Host 不匹配任何
已配置域名」的请求（即用 IP 访问，含旧书签），全部 301 到控制台域名：

```text
http://<服务器IP>/            → 301 https://app.kevivian.com/
http://<服务器IP>/realms/...  → 301 https://app.kevivian.com/realms/...
```

IP 上不再终止 OIDC（口令明文过公网），也不再有「IP issuer 与域名 issuer 分叉」的问题。
配合 `compose.server.yml` 的默认绑定 `TRIAGEDECK_APP_HOST_BIND=127.0.0.1` /
`TRIAGEDECK_KEYCLOAK_HOST_BIND=127.0.0.1`，8080 / 8081 只允许本机 nginx 反代，不再暴露公网。
决策与回退路径见 [ADR-0024](../adr/0024-domain-first-entry.md)。

首页是构建期产出的纯静态页（React 第二入口），登录前的 `/landing/**` 与 `/assets/**`
由 `SecurityConfig` 匿名放行；点击 Login 跳到 `https://app.kevivian.com/`（默认中文，
不带查询参数；英文暂带 `?lang=en`），由控制台现有的 OIDC 流程接管，认证链路不变。

Keycloak 用 `KC_PROXY_HEADERS=xforwarded` 读取 `X-Forwarded-Proto/Host`，
但 issuer 以 `KC_HOSTNAME` 为准，所以 `KC_HOSTNAME` 必须是完整公网地址。

### 2.2 `/admin/` 访问控制（Keycloak 管理后台）

`/admin/` 是 Keycloak Admin Console 与 Admin REST，公网裸奔等于把管理员登录页交给全网
（腾讯云高危通知的暴露面之一，ADR-0030）。模板里留 `@@ADMIN_ACCESS@@` 占位，
由 `install-reverse-proxy.sh` 渲染成两种形态之一：

| 模式 | 渲染结果 | 触发方式 |
|---|---|---|
| Basic Auth | `auth_basic $td_admin_basic` + `auth_basic_user_file` | 凭据文件存在 + `--admin-basic-auth`（或默认 `auto`） |
| 全禁 | `deny all` → 403 | `--no-admin-access`，或 `auto` 且凭据文件不存在 |

模板顶部还会渲染一个 `map`：

```nginx
map $http_authorization $td_admin_basic {
    default       "TriageDeck Keycloak Admin";
    "~*^Bearer "  "off";
}
```

**为什么需要它**：Admin Console 的 SPA 用 `Authorization: Bearer <token>` 调
`/admin/serverinfo` 与 `/admin/realms/**`。HTTP 的 `Authorization` 头只有一个，SPA 设了
Bearer 就顶掉了浏览器缓存的 Basic 凭据；如果 `/admin/` 一律强制 Basic，这些 XHR 全部
401，表现为**登录看似成功、页面立刻弹回登录页、再登录一直循环**。有了 `map`，带 Bearer
的请求跳过 Basic，令牌交给 Keycloak 自己校验；不带任何凭据的请求仍是 401。

凭据文件固定在服务器 `/etc/nginx/triagedeck-admin.htpasswd`，**不进仓库、不写进脚本**：

```bash
sudo apt-get install -y apache2-utils
sudo htpasswd -c /etc/nginx/triagedeck-admin.htpasswd nginx_keycloak
sudo chown root:www-data /etc/nginx/triagedeck-admin.htpasswd
sudo chmod 640 /etc/nginx/triagedeck-admin.htpasswd
sudo ./scripts/install-reverse-proxy.sh --admin-basic-auth
```

访问 `https://app.kevivian.com/admin/` 会先弹浏览器原生登录框（这一层是 nginx），
通过后才进入 Keycloak 管理员登录页。改密码用 `sudo htpasswd <文件> <用户>`
（不带 `-c`，否则会清空其它用户），改完 `sudo systemctl reload nginx`。

**这里有两道完全独立的登录，凭据不能混用：**

| 顺序 | 界面特征 | 账号 | 密码来源 |
|---|---|---|---|
| 1 | 浏览器原生灰色弹框，标题 `TriageDeck Keycloak Admin` | htpasswd 里的用户（如 `nginx_keycloak`） | 服务器 `/etc/nginx/triagedeck-admin.htpasswd` |
| 2 | Keycloak 自己的登录页（Username or email） | master realm 的 `admin` | 服务器 `/opt/triagedeck/.env` 的 `KEYCLOAK_ADMIN_PASSWORD` |

第 1 道通过后浏览器会缓存 Basic 凭据，刷新时不再弹框，容易误以为「只有一道登录」，
把 nginx 账号填进 Keycloak 表单就会得到 `Invalid username or password`。要看 Keycloak 的
管理员密码（只读，不要写进仓库/文档）：

```bash
sudo grep '^KEYCLOAK_ADMIN_PASSWORD=' /opt/triagedeck/.env
```

注意 Keycloak 管理控制台登录的是 **master realm**，用户必须叫 `admin`；控制台里
`triagedeck` realm 的同名 `admin` 用户是业务演示账号（`KC_DEMO_ADMIN_PASSWORD`），
不能用来登录管理控制台。

服务器 `.env` 里几个容易混淆的密码键（见 `/opt/triagedeck/.env`）：

| 键 | 用途 |
|---|---|
| `KEYCLOAK_ADMIN_PASSWORD` | **管理控制台 master realm 的 `admin` 密码**，就是这个 |
| `KC_DEMO_ADMIN_PASSWORD` | `triagedeck` realm 的演示用户 `admin`，登不了控制台 |
| `KC_DEMO_OPERATOR_PASSWORD` / `KC_DEMO_VIEWER_PASSWORD` | 其余演示账号 |

只取管理密码、不打印其它键：

```bash
sudo sed -n 's/^KEYCLOAK_ADMIN_PASSWORD=//p' /opt/triagedeck/.env
```

> `/realms/` 与 `/resources/` 必须保持公开：前者是 OIDC 发现/令牌/登录页，后者是登录页静态资源。
> `/realms/master/` 也不能封——Admin Console 的登录端点就在 master realm 下。

### 2.3 443 兜底：拒绝无 SNI 握手

`deploy/nginx/triagedeck-ip.conf` 额外提供 `listen 443 ssl default_server` +
`ssl_reject_handshake on;`：用 IP 直接打 443、或 SNI 不匹配任何已配置域名时，TLS 握手
在证书交换前就被中止，扫描器拿不到 Keycloak 指纹，也不会被判定为「Keycloak 暴露在 443」。

```text
curl -kI https://<服务器IP>/          → 握手失败（不是 200/301/403）
curl -I  https://app.kevivian.com/   → 正常（SNI 匹配）
```

两个 HTTPS 站点另外加了 `server_tokens off;`（不暴露 nginx 版本）与
`Strict-Transport-Security: max-age=31536000`（不含 `includeSubDomains`）。

### 2.4 管理控制台的入口与 realm 作用域

| 地址 | 结果 | 说明 |
|---|---|---|
| `/admin/` | **302 → `/admin/master/console/`** | 规范入口，不用手敲 master 路径 |
| `/admin/master/console/` | 200 | 用 master realm 的 `admin` 登录，可管理所有 realm |
| `/admin/triagedeck/console/` | 200，但登录被拒 | 只允许**该 realm 的**管理员，见下 |
| `/admin/triage/console/` | 404 | 没有叫 `triage` 的 realm（注意是 `triagedeck`） |

realm 作用域控制台的权限判定用的是 **`realm-management` 客户端下的 `realm-admin` 客户端角色**，
不是本项目的业务 `admin` 角色。本项目 `triagedeck` realm 里的 `admin/operator/viewer` 是 Casbin
业务角色（控制台页面用），与 Keycloak 管理权限无关；目前也没有任何用户被授予
`realm-admin`，所以 `/admin/triagedeck/console/` 一定登录失败——这是预期行为，不是故障。

推荐用法：登录 `/admin/`（即 master console），用左上角 realm 下拉框切到 `triagedeck`。
master 的 `admin` 已经具备跨 realm 管理能力（实测 `GET /admin/realms/triagedeck` 返回 200）。

控制台顶栏的「Keycloak Admin console」按钮也指向这个规范入口 `${serverBaseUrl}/admin/`
（见 `frontend/src/auth/keycloakUrls.ts`），且只对业务角色 `admin` 显示：对
operator/viewer/guest 显示只会跳到一个必然失败的页面。

若确实想让某人只管理单个 realm，再单独授予客户端角色：

```bash
kcadm=/opt/keycloak/bin/kcadm.sh
# 在容器内执行：docker compose -f compose.server.yml exec keycloak $kcadm ...
$kcadm config credentials --server http://127.0.0.1:8080 --realm master --user admin --password "$KEYCLOAK_ADMIN_PASSWORD"
$kcadm add-roles -r triagedeck --uusername <user> --cclientid realm-management --rolename realm-admin
```

## 3. 仓库里的文件

| 文件 | 服务器落点 |
|---|---|
| [`deploy/nginx/triagedeck.conf`](../deploy/nginx/triagedeck.conf) | `/etc/nginx/sites-available/triagedeck` → `sites-enabled/` |
| [`deploy/nginx/triagedeck-landing.conf`](../deploy/nginx/triagedeck-landing.conf) | `/etc/nginx/sites-available/triagedeck-landing` → `sites-enabled/` |
| [`deploy/nginx/triagedeck-ip.conf`](../deploy/nginx/triagedeck-ip.conf) | `/etc/nginx/sites-available/triagedeck-ip` → `sites-enabled/`（80 default_server 301 到控制台域名 + 443 default_server 拒绝握手） |
| [`deploy/nginx/triagedeck-proxy.conf`](../deploy/nginx/triagedeck-proxy.conf) | `/etc/nginx/snippets/triagedeck-proxy.conf` |
| [`scripts/install-reverse-proxy.sh`](../scripts/install-reverse-proxy.sh) | 安装脚本（幂等）；`--landing-domain` / `--no-landing` 控制官网 site，`--ip-entry` / `--no-ip-entry` 控制 IP 跳转站点，`--admin-basic-auth` / `--no-admin-access` 控制 `/admin/` 访问策略 |

## 4. 首次部署顺序

前提：

- `app.kevivian.com` 与 `kevivian.com`、`www.kevivian.com` 的 A 记录都指向服务器公网 IP；
- 根域在 Cloudflare 上保持**仅 DNS（灰云）**，与 `app` 一致，否则 certbot HTTP-01 与 TLS 终止行为会和现有部署不一致；
- 腾讯云安全组放行 **80/TCP、443/TCP**；
- 仓库已 checkout 到 `/opt/triagedeck`。

> 现状（2026-12-08）：`kevivian.com`、`www.kevivian.com`、`app.kevivian.com` 都已解析到
> `1.15.146.245`，备案已通过；官网证书（SAN 含 www）由脚本自动申请。

```bash
cd /opt/triagedeck

# 1) 先让栈跑起来（nginx 要连 127.0.0.1:8080 / 8081）
sudo docker compose -f compose.server.yml up -d --wait --wait-timeout 420

# 2) 安装 nginx 入口（首次会申请两张证书：控制台一张，官网一张含 www SAN）
sudo ./scripts/install-reverse-proxy.sh \
  --domain app.kevivian.com \
  --landing-domain kevivian.com \
  --email you@example.com --prune-legacy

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
sudo ./scripts/install-reverse-proxy.sh          # 证书已存在时不会重复申请（默认两个域名都装）
```

只装控制台（例如官网域名还没准备好）：

```bash
sudo ./scripts/install-reverse-proxy.sh --no-landing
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

### 5.1 官网首页（根域）

```bash
LANDING=kevivian.com
curl -sSkI --resolve $LANDING:443:127.0.0.1 https://$LANDING/
curl -sSkI --resolve www.$LANDING:443:127.0.0.1 https://www.$LANDING/
curl -sSk  --resolve $LANDING:443:127.0.0.1 https://$LANDING/ | grep -o 'assets/[^"]*'
# 游客按钮的前提：根域必须能读到运行期配置，而不是落到 404 白名单（ADR-0033）
curl -sSk  --resolve $LANDING:443:127.0.0.1 https://$LANDING/runtime-config.js
```

| 检查 | 期望 |
|---|---|
| `https://kevivian.com/` | `200`，HTML 含 `<title>TriageDeck` 与 `/assets/landing-*.js` |
| 首页引用的 `/assets/...` | `200`，`content-type: application/javascript` / `text/css` |
| `https://kevivian.com/runtime-config.js` | `200`，内容以 `window.__TD_CONFIG__ = ` 开头；后端启用了游客时含 `"guest":{...}` |
| `https://www.kevivian.com/` | `301 https://kevivian.com/` |
| `http://kevivian.com/` | `301 https://kevivian.com/` |
| `https://kevivian.com/api/whoami` | `404`（根域白名单，不代理 API） |
| `https://kevivian.com/api/site/visits` | `200`（匿名计数；ADR-0034，只精确放行这一个 `/api` 路径） |
| 登录按钮 | 中文（默认语言）跳到 `https://app.kevivian.com/`（不带查询参数）；英文暂跳 `https://app.kevivian.com/?lang=en`，随后进入 Keycloak 登录页 |
| 游客登录按钮 | 上面 `/runtime-config.js` 含 `guest` 时才显示；点击进入 `https://app.kevivian.com/?guest=1` 的只读会话。返回 `404` 时按钮必然消失 |

### 5.2 控制台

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
| 根域 502 / 连接被重置 | 先确认 `dig +short kevivian.com` 有 A 记录，并且 Cloudflare 上是灰云（仅 DNS）；橙云会改写 TLS 终止位置 |
| 官网白屏且 `/assets/*.js` 404 | 新镜像没上线：首页与资源都在 app jar 里，CD 必须重建 app（`docker compose -f compose.server.yml up -d app`） |
| 续期 | certbot 默认 systemd timer；`sudo certbot renew --dry-run` 自检，reload 由 `--deploy-hook` 或 timer 处理 |
| `http://IP/` 不跳转 | `default_server` 站点没装：`sudo ./scripts/install-reverse-proxy.sh --ip-entry` |
| `https://kevivian.com` 报 `ERR_CERT_COMMON_NAME_INVALID` | 官网 443 站点或证书缺失：脚本装 `triagedeck-landing` 并申请 `kevivian.com`+`www` 证书（见 §4） |
| 想临时回到 IP 直连 | 需要同时改三处（仅应急，口令明文）：`.env` 把 `KEYCLOAK_PUBLIC_URL` 改回 IP origin、`TRIAGEDECK_APP_HOST_BIND`/`TRIAGEDECK_KEYCLOAK_HOST_BIND` 改回 `0.0.0.0`、重建 keycloak 与 app；ip 站点改为反代（参考 ADR-0023）。 |
| 打开根域看到「备案」提示页 / HTTPS 直接 reset | 曾因未备案被拦截，见 §6.1；备案通过后应已解除，若仍复现按该节排查接入层 |

### 6.1 未备案拦截（`kevivian.com` 被 302 到 dnspod webblock）

> 2026-12-08 更新：备案已通过，本节保留作历史排障参考与「域名再被拦」时的判定依据。

症状（2026-12-07 实测）：

```text
curl -sI http://kevivian.com/     → 302 Location: https://dnspod.qcloud.com/static/webblock.html?d=kevivian.com
curl -sI https://kevivian.com/    → curl: (35) Recv failure: Connection reset by peer（443 端口本身可连）
curl -sI http://www.kevivian.com/ → 同样 302 到 webblock
curl -sI -H 'Host: app.kevivian.com' http://IP:8080/ → 同样 302（说明拦截按 Host/SNI 生效，换端口绕不过）
curl -sI http://IP:8080/          → 200（Host 是 IP，不触发域名拦截）
```

判定要点：

1. **拦截在接入层，不在 nginx**：服务器本机 `--resolve ...:127.0.0.1` 访问同一个域名是 200。
2. **按域名生效，任意端口**：所以「改用 8443/8080 + 域名」不能绕过；只有用 IP 访问可以。
3. **备案是按网站域名登记的**：`app.kevivian.com` 已在备案内 → 正常；apex `kevivian.com`
   不在备案内 → 被拦。所以「app 正常、根域被拦」是预期现象，不是配置回退。
4. 完成备案（或把 `kevivian.com` 加到现有备案的网站域名里）后，apex 与 www 自动解除，不需要改代码。

备案期间的可用入口（不依赖域名）：

```text
http://1.15.146.245:8080/landing/index.html   # 官网首页（新镜像已内置）
http://1.15.146.245:8080/landing/             # 同上，SPA 路由兼容（SpaWebConfig 转发）
```

> 备案通过后再执行 `sudo ./scripts/install-reverse-proxy.sh --landing-domain kevivian.com --email <邮箱>`
> 正式启用 `https://kevivian.com`。

## 7. 安全建议（可选收紧）

nginx 就绪后，app / keycloak 不必再对公网监听：

```bash
cd /opt/triagedeck
sudo sed -i -e 's|^TRIAGEDECK_APP_HOST_BIND=.*|TRIAGEDECK_APP_HOST_BIND=127.0.0.1|' \
             -e 's|^TRIAGEDECK_KEYCLOAK_HOST_BIND=.*|TRIAGEDECK_KEYCLOAK_HOST_BIND=127.0.0.1|' .env
sudo docker compose -f compose.server.yml up -d --wait
```

CD 的健康检查走 `127.0.0.1:8080`，收紧后仍然通过。

## 7.1 配置清单：哪些在仓库、哪些只在服务器

`nginx -s reload` / `systemctl restart nginx` / 重启服务器都**不会**丢配置——它们只是重新读
`/etc/nginx` 下的文件。需要担心的是**换机器或 `/etc` 被重建**，那时要看下面这张表补什么。

| 文件 | 来源 | 仓库里有没有 |
|---|---|---|
| `/etc/nginx/sites-available/triagedeck` | `install-reverse-proxy.sh` 渲染 `deploy/nginx/triagedeck.conf` | ✅ 模板在仓库，渲染结果与模板一一对应 |
| `/etc/nginx/sites-available/triagedeck-ip` | 直接拷贝 `deploy/nginx/triagedeck-ip.conf` | ✅ 逐字节相同 |
| `/etc/nginx/sites-available/triagedeck-landing` | 直接拷贝 `deploy/nginx/triagedeck-landing.conf` | ✅ 逐字节相同 |
| `/etc/nginx/snippets/triagedeck-proxy.conf` | 直接拷贝 `deploy/nginx/triagedeck-proxy.conf` | ✅ 逐字节相同 |
| `/etc/nginx/sites-enabled/*` | 脚本创建的软链 | ❌ 由脚本重建 |
| `/etc/nginx/triagedeck-admin.htpasswd` | `htpasswd -c` 手工生成 | ❌ **刻意不入库**（口令），换机要重建 |
| `/etc/letsencrypt/{live,options-ssl-nginx.conf,ssl-dhparams.pem}` | certbot 申请/生成 | ❌ 由 certbot 重建（脚本带 `--email` 会自动申请） |
| `/etc/nginx/nginx.conf` | Ubuntu 软件包默认，**未改动** | ❌ 不需要 |
| `/etc/nginx/sites-available/default` | Ubuntu 软件包默认，**未启用** | ❌ 不需要 |

核实方法（服务器上执行，输出应与仓库一致）：

```bash
cd /opt/triagedeck
git status --short deploy/nginx scripts/install-reverse-proxy.sh   # 期望为空
sudo diff <(sudo cat /etc/nginx/sites-available/triagedeck) /dev/null >/dev/null || true
sudo nginx -t
```

换机器/重建 `/etc` 后的恢复顺序：

```bash
cd /opt/triagedeck
sudo apt-get install -y nginx apache2-utils
sudo htpasswd -c /etc/nginx/triagedeck-admin.htpasswd nginx_keycloak   # 重设 /admin/ 口令
sudo ./scripts/install-reverse-proxy.sh --admin-basic-auth --email you@example.com
```

不跑脚本也不会「配置丢失」：已写入磁盘的站点文件一直在，`nginx -t` 通过就能 reload。

## 8. 变更记录

| 日期 | 变更 |
|---|---|
| 2026-12-03 | 新建。服务器已落地 nginx + Let's Encrypt，`KEYCLOAK_PUBLIC_URL` 切到 `https://app.kevivian.com`，登录链路实测通过 |
| 2026-12-09 | `/admin/` 加 nginx 访问控制（Basic Auth / deny all）；Bearer 请求跳过 Basic（修 Admin Console 登录循环）；新增 443 `default_server` + `ssl_reject_handshake`；`server_tokens off` + HSTS；补配置清单与恢复步骤（§7.1） |
| 2026-12-07 | 增加官网首页入口：根域 `kevivian.com` 反代到 app 的 `/landing/index.html` + `/assets/`（同一镜像，Vite 第二入口），`www` 301；新增 `triagedeck-landing.conf`，安装脚本支持 `--landing-domain` / `--no-landing` 与含 www SAN 的证书 |
