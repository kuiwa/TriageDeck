# Cloudflare Tunnel 接入方案（kevivian.com）

> 状态：运维方案 v1.1（2026-11-30）
> 适用：单机 `docker compose` 部署；域名 `kevivian.com` 的 NS 已托管在 Cloudflare。
> ⚠️ **现状（2026-12-03）**：隧道已停用；`docker-compose.public.yml` 已删除，公网地址改由 `.env` 的
> `KEYCLOAK_PUBLIC_URL` 控制（`KC_HOSTNAME` 与 app 的 issuer 都从它派生）。本文出现的
> `-f docker-compose.public.yml` 请忽略，等价做法是设 `KEYCLOAK_PUBLIC_URL=https://auth.kevivian.com`。
> 当前部署方式见 [cd-deployment.md](./cd-deployment.md)。
>
> 配套脚本：`scripts/cloudflare-tunnel.sh`

---

## 0. 开工前必须确认的两件事（本环境实测结论）

### 0.1 `app.kevivian.com` 已经被占用

实测（2026-11-30）：`https://app.kevivian.com/` 返回 **200**，内容是 TriageDeck 的静态前端
（`<title>TriageDeck</title>`，`cf-cache-status: HIT`），但 `/actuator/health`、`/api/whoami`、
`/runtime-config.js` 全是 **404** —— 说明那里是**只有前端、没有后端**的静态托管，不是隧道。

`auth.kevivian.com` 目前不存在（NXDOMAIN）。

所以有三条路，脚本默认走第 3 条，**前两条要你先在 Cloudflare 后台动手**：

| 选择 | 做法 | 代价 |
|---|---|---|
| ① 覆盖旧的静态站 | Cloudflare → DNS 删除 `app` 记录 → 再建隧道 | 旧演示站下线 |
| ② 保留旧站，隧道换子域 | `CF_APP_HOST=deck.kevivian.com ./scripts/cloudflare-tunnel.sh setup`，并把 `docker-compose.public.yml` 里的 `app.kevivian.com` 一并改掉 | 登录回跳域名变成 `deck.*` |
| ③ 直接用 `app` | 先删 `app` 的旧记录，再 `setup`（脚本只会警告，不会替你删） | 同 ① |

> 脚本在 `setup` / `token-run` 前会做 DNS 预检（DNS-over-HTTPS 判断有没有 `Answer`），
> 已有记录时只警告不阻断，避免误删你的站点。

### 0.2 Codespaces 里没有浏览器

`cloudflared tunnel login` 会在 `localhost:<随机端口>` 起回调服务，而浏览器在你自己的电脑上，
回调打不回容器 —— 所以 **Codespaces 只能用 Token 模式**（§4.2）。脚本已内置判断：
检测到 `CODESPACES` / `REMOTE_CONTAINERS` / `CI` 或 Linux 下无 `DISPLAY` 时，`setup` 直接给出 Token 步骤并退出，不会卡住。

---

## 1. 目标与拓扑

把本机跑着的 TriageDeck 暴露到公网，**不申请公网 IP、不在路由器上做端口映射、不开放任何入站端口**：

| 公网地址 | 本机 Origin | 说明 |
|---|---|---|
| `https://app.kevivian.com` | `http://127.0.0.1:8080` | TriageDeck SPA + `/api` |
| `https://auth.kevivian.com` | `http://127.0.0.1:${KEYCLOAK_HOST_PORT}` | Keycloak（登录页、token 端点） |

> 本仓库当前环境 `KEYCLOAK_HOST_PORT=8082`（8081 被占用），脚本会从 `.env` 自动读取，
> 上表默认按 8082 理解。**写成 8081 会得到 502。**

```mermaid
flowchart LR
  B[Browser] -->|HTTPS 443| CF[Cloudflare 边缘<br/>kevivian.com zone]
  CF -->|QUIC 出站隧道<br/>无需入站端口| CL[cloudflared<br/>本机]
  CL -->|HTTP| APP[TriageDeck app<br/>127.0.0.1:8080]
  CL -->|HTTP| KC[Keycloak<br/>127.0.0.1:8082]
  APP -.->|JWKS 内网<br/>keycloak:8080| KC
```

- TLS 在 Cloudflare 边缘终止，源站全程走隧道加密链路，本机只需能**出站**访问 Cloudflare。
- 拆分两个子域的原因：Keycloak 的 `iss`、`redirect_uri`、CORS 都按 host 计算，`app` 与 `auth` 分开后语义最清晰，也不用给 Keycloak 做路径前缀重写。

---

## 2. 方案选择

| 方案 | 是否采用 | 适用环境 | 原因 |
|---|---|---|---|
| Named Tunnel + 本地 `config.yml` | ✅ 默认 | 有浏览器的本机 / 服务器 | 配置可版本化、脚本幂等、可 `systemd` 常驻；DNS 记录稳定 |
| Named Tunnel + Token（Dashboard 托管 ingress） | ✅ Codespaces 唯一可行 | Codespaces / 无浏览器容器 | `tunnel login` 的回调指向浏览器所在机器，远程容器拿不到 `cert.pem`；Token 模式不需要本地登录 |
| `trycloudflare.com` 临时隧道 | ❌ | — | 每次随机域名，与固定域名和 Keycloak 回跳地址冲突 |
| ngrok / frp | ❌ | — | 多一个账号或一台公网机器，且没有现成的 zero-trust 能力 |

- **模式 A（本地 config）**：`cloudflared` 读取 `~/.cloudflared/config.yml`，凭证文件也在仓库外。
- **模式 B（Token）**：隧道、ingress、DNS 全部在 Zero Trust 后台配，本机只跑 `cloudflared tunnel run`，token 通过环境变量传入。

> 判断标准只有一个：**能不能在这台机器上完成浏览器授权**。能 → 模式 A；不能（Codespaces、纯 SSH 容器、CI）→ 模式 B。

---

## 3. 前置条件

1. `kevivian.com` 的 NS 已指向 Cloudflare（Dashboard 显示 Active）。
2. 容器能正常起（含 Kafka/Redis 时用完整编排）：

   ```bash
   docker compose up -d --build
   curl -s localhost:8080/actuator/health          # {"status":"UP"}
   curl -s localhost:8082/realms/triagedeck/.well-known/openid-configuration | head -c 120
   ```

   > 本环境 Keycloak 发布在 **8082**（`KEYCLOAK_HOST_PORT=8082`）。默认 8081 只在没被占用时成立。

3. 安装 `cloudflared`（脚本可以代劳）：

   ```bash
   # 已装好就跳过；Codespaces / dev container 重建后需要重装
   ./scripts/cloudflare-tunnel.sh install-cloudflared
   cloudflared --version            # 本环境实测 2026.11.2
   ```

   手装方式：

   ```bash
   # macOS
   brew install cloudflared

   # Debian / Ubuntu：按 https://pkg.cloudflare.com/ 添加源后
   sudo apt install cloudflared
   ```

> 脚本默认假设 `cloudflared` 跑在**宿主机**上。若 Keycloak 不在 8081，用
> `KEYCLOAK_HOST_PORT=8082` 或 `CF_AUTH_ORIGIN=http://127.0.0.1:8082` 指定。
> 本仓库当前环境 Keycloak 实际映射为 **8082**（8081 被占用），脚本会从 `.env` 自动读取
> `KEYCLOAK_HOST_PORT`，无需额外设置。

---

## 4. 一次性创建（脚本）

### 4.1 模式 A：本地 config（有浏览器的机器）

```bash
chmod +x scripts/cloudflare-tunnel.sh

# 1) 创建隧道 + 写 config + 建两条 DNS（首次会打开浏览器要你选 zone）
./scripts/cloudflare-tunnel.sh setup

# 2) 前台跑起来，先确认通（另开一个终端）
./scripts/cloudflare-tunnel.sh run
```

`setup` 做了四件事，且可重复执行：

1. 校验本机 `app` / `keycloak` 是否可达（不可达只告警，方便先建隧道）。
2. `cloudflared tunnel login`：产出 `~/.cloudflared/cert.pem`（已有则跳过）。
3. `cloudflared tunnel create triagedeck`：产出隧道 UUID 与 `~/.cloudflared/<UUID>.json`（已存在则复用）。
4. 写 `~/.cloudflared/config.yml`，并 `cloudflared tunnel route dns` 把两个子域指到 `<UUID>.cfargotunnel.com`。

### 4.2 模式 B：Token（Codespaces / 无浏览器环境）

Codespaces 里 `cloudflared tunnel login` **一定失败**：它会在 `localhost:xxxxx` 起回调服务，
而浏览器跑在你自己的电脑上，回调打不到容器里。所以走 Token 模式，一次在后台点几下，之后纯命令行。

**第 1 步（浏览器，只在 Cloudflare 后台做一次）**

1. 打开 <https://one.dash.cloudflare.com> → Networks → Tunnels → **Create a tunnel**。
2. 选 **Cloudflared**，名字填 `triagedeck`，保存。
3. 在「Install connector」页选择 **Docker** 或 **Debian**，复制那条 `--token eyJ...` 里的 token。
   （只复制 token 本身，不要复制整条命令。）
4. 切到 **Routes** → **Public application**（旧版 UI 叫「Public Hostnames」标签，二者是同一个功能），加两条：

   | Subdomain | Domain | Path | Service |
   |---|---|---|---|
   | `app` | `kevivian.com` | 空 | `HTTP://localhost:8080` |
   | `auth` | `kevivian.com` | 空 | `HTTP://localhost:8082` |

   > UI 字段叫法对照：Subdomain + Domain + Path → 拼成公网主机名；
   > **Service → Type 选 `HTTP`**（不是 HTTPS，TLS 由 Cloudflare 边缘终止），
   > **Service → URL 填 `localhost:8080`**（不带 `http://` 前缀，也不要填容器名）。

   > 这里的 `localhost` 是 **cloudflared 进程所在的机器**。cloudflared 装在 dev container 里，
   > `docker compose` 的端口也发布在同一个容器的 netns 上，所以 `localhost` 能直连。
   > 本环境实测：`127.0.0.1:8080/actuator/health` → 200，`127.0.0.1:8082/realms/...` → 200。

5. 保存。DNS 记录由 Dashboard 自动创建，不需要手工加 CNAME。

   > 如果 `app.kevivian.com` 已经指向旧的静态站点（见 §0.1），Dashboard 建记录会失败。
   > 要么先在 Cloudflare → DNS 删掉旧记录，要么把 Subdomain 换成 `deck`（对应脚本用
   > `CF_APP_HOST=deck.kevivian.com`，并且 `docker-compose.public.yml` 与 Keycloak
   > 回跳地址一起改）。

**第 2 步（终端）**

```bash
# token 只写进 .env（已 gitignore），不写进命令行历史，也不要贴到聊天里
printf 'CLOUDFLARE_TUNNEL_TOKEN=%s\n' 'eyJ...' >> .env

chmod +x scripts/cloudflare-tunnel.sh
./scripts/cloudflare-tunnel.sh token-run      # 前台运行，Ctrl-C 停止
./scripts/cloudflare-tunnel.sh status         # 另开终端看进程 + 公网状态码
```

脚本把 token 以 `TUNNEL_TOKEN` 环境变量传给 cloudflared（cloudflared 原生支持该变量），
不会出现在 `ps`/`argv` 里。

**想用 Docker 跑：用 `docker-run`，不要直接抄后台给的命令**

```bash
./scripts/cloudflare-tunnel.sh docker-run
```

它等价于：

```bash
docker run --rm --name cloudflared-triagedeck \
  --network host \
  -e TUNNEL_TOKEN \
  cloudflare/cloudflared:latest tunnel --no-autoupdate run
```

> ⚠️ **`--network host` 是必须的**。Cloudflare 后台给的示例命令没有这个参数，
> 容器会落在默认 `bridge` 网络上，此时容器里的 `localhost:8080` 指向**容器自己**，
> 隧道虽然显示 "Registered tunnel connection"，但公网访问一律 **502**。
> 加上 `--network host` 后容器与宿主机共享 netns，`localhost:8080` 才是真的 app。
>
> 替代做法：保留 bridge，改用 `--add-host=host.docker.internal:host-gateway`，
> 并把后台的 Service 改成 `host.docker.internal:8080` / `:8082`。不如 `--network host` 直观。
>
> 另一个坑：cloudflared 镜像里**没有 shell**（distroless），`docker exec ... sh` 会报
> `executable file not found`。想健康检查用 `docker logs`，不要 `exec`。
>
> 补：`docker run` 的 token 虽然用 `-e` 传入不进 argv，但 `docker inspect` 能看到 `Env`。
> 安全要求高的环境用原生 `token-run`（环境变量在进程内，不进容器元数据）。

> ⚠️ **端口号必须是容器「宿主机侧」的端口**：本环境 Keycloak 映射为 `8082:8080`
> （宿主 8082 → 容器 8080），app 为 `8080:8080`。写错成 `8081` 会得到 502。
> 用 `docker compose ps` 确认，或让脚本 `token-run` 的 preflight 帮你检查。
>
> ⚠️ **Codespaces 是临时环境**：容器闲置会被回收，重建后隧道进程、`.env` 里的 token、
> 本地 docker 数据都可能丢失。需要长期在线就用一台常开的机器跑模式 A/B，
> Codespaces 只做联调验证。

**第 3 步**：跳到 §5 改应用侧配置，否则登录会 401 循环。

### 4.3 两种模式对照

| 能力 | 模式 A | 模式 B |
|---|---|---|
| 需要 `cloudflared tunnel login` | 是 | 否 |
| ingress 配置位置 | `~/.cloudflared/config.yml` | Zero Trust Dashboard |
| DNS 创建方式 | `cloudflared tunnel route dns` | Dashboard 自动 |
| 脚本命令 | `setup` / `run` / `dns` / `print-config` / `teardown` | `token-run` / `docker-run` |
| 常驻 | `install-service`（读 config） | `install-service`（读 `/etc/cloudflared/*.env`） |
| Codespaces 可用 | ❌ | ✅ |

生成的 config.yml（仅模式 A）：

```yaml
tunnel: 6f1c...UUID
credentials-file: /home/you/.cloudflared/6f1c...UUID.json

ingress:
  - hostname: app.kevivian.com
    service: http://127.0.0.1:8080
    originRequest:
      connectTimeout: 30s
  - hostname: auth.kevivian.com
    service: http://127.0.0.1:8082
    originRequest:
      connectTimeout: 30s
  - service: http_status:404      # 未匹配主机名一律 404
```

其他命令：

| 命令 | 模式 | 用途 |
|---|---|---|
| `status` | A/B | 隧道连接数、本机进程、两个域名当前 HTTP 状态码 |
| `dns` | A | 只补/修 DNS 记录 |
| `print-config` | A | 打印实际使用的 `config.yml` |
| `install-service` | A/B | Linux 写 `cloudflared-triagedeck.service` 并开机自启 |
| `teardown` | A | 删除隧道（DNS 记录需去 Dashboard 手删） |

> **坑：`hostname` 已有 A/AAAA 记录** 时 `route dns` 会失败。先到 Cloudflare → DNS 删掉旧记录再跑 `./scripts/cloudflare-tunnel.sh dns`。Token 模式下在 Dashboard 里删。

---

## 5. 应用侧配置（必须，否则登录必挂）

### 5.1 为什么必须改

`cloudflared` 只是把请求转进来，应用自己不知道外面是 `https://`。以下三处必须与公网主机名对齐：

| 位置 | 现状（本环境） | 公网部署要求 |
|---|---|---|
| Keycloak 的 `KC_HOSTNAME` | `http://localhost:8082` | `https://auth.kevivian.com` |
| 后端校验的 `issuer` | `http://localhost:8082/realms/triagedeck` | `https://auth.kevivian.com/realms/triagedeck` |
| SPA 客户端的回跳地址 | 只有 `localhost` | 加 `https://app.kevivian.com/callback` |

若只建隧道不改这三处：浏览器会被 Keycloak 重定向回 `localhost`，或后端因 `iss` 不匹配持续返回 401，表现为"登录后又跳登录"。

### 5.2 叠加 `docker-compose.public.yml`（仓库已提供）

不覆盖默认编排，用叠加文件，本地开发照旧。仓库根已有 `docker-compose.public.yml`：

```bash
docker compose -f docker-compose.yml -f docker-compose.public.yml up -d keycloak app
```

它只覆盖这些环境变量：

| 服务 | 变量 | 值 | 作用 |
|---|---|---|---|
| keycloak | `KC_HOSTNAME` | `https://auth.kevivian.com` | issuer / 登录页 / admin 都按公网地址生成 |
| keycloak | `KC_PROXY_HEADERS` | `xforwarded` | 信任 Cloudflare 的 `X-Forwarded-*`，否则报 `HTTPS required` |
| app | `KEYCLOAK_ISSUER_URI` | `https://auth.kevivian.com/realms/triagedeck` | 与 token 的 `iss` 对齐 |
| app | `KEYCLOAK_JWK_SET_URI` | `http://keycloak:8080/...` | 验签走内网，隧道挂了也能启动 |
| app | `KC_ADMIN_BASE_URL` | `http://keycloak:8080` | 审计采集器走内网 |

> 不带 `-f docker-compose.public.yml` 时行为与原来完全一致（`docker compose up -d` 不受影响）。

> 前端**不需要重新构建**：`/runtime-config.js` 由 `RuntimeConfigController` 按
> `KEYCLOAK_ISSUER_URI` 的前缀下发 `window.__TD_CONFIG__.keycloakUrl`，
> 设置成 `https://auth.kevivian.com` 后浏览器自动去公网 Keycloak 登录。

### 5.3 Keycloak 给 SPA 客户端加公网地址

#### 方式一：脚本（推荐，幂等）

```bash
./scripts/cloudflare-tunnel.sh keycloak-uris
```

用 Keycloak 容器自带的 `kcadm.sh` 读当前配置、合并后写回，已有则跳过：

```
[ok] 已为 triagedeck-spa 添加：
    redirect : https://app.kevivian.com/callback
    origin   : https://app.kevivian.com
    logout   : https://app.kevivian.com/*
```

再跑一次会输出「已有公网回跳地址，无需修改」。凭据取自 `.env` 的 `KEYCLOAK_ADMIN_PASSWORD`。

> 必须走 API：realm 只在首次 `--import-realm` 时读 `realm-export.json`，
> 之后改那个 JSON 对已存在的数据库**完全无效**。

#### 方式二：Admin Console 手工加

`https://auth.kevivian.com/admin` → realm `triagedeck` → Clients → `triagedeck-spa`：

| 字段 | 追加值 |
|---|---|
| Valid redirect URIs | `https://app.kevivian.com/callback` |
| Web origins | `https://app.kevivian.com` |
| Advanced → Post logout redirect URIs | `https://app.kevivian.com/*` |

> 若启用了 iframe 静默续期（`silent_redirect_uri`），还要加
> `https://app.kevivian.com/silent-renew.html`。当前 `src/auth/userManager.ts`
> 没有配置该字段，使用 refresh token 静默续期，通常无需加。

#### 验证白名单真的生效

```bash
CC=$(python3 -c "import base64,hashlib;print(base64.urlsafe_b64encode(hashlib.sha256(b'x'*32).digest()).rstrip(b'=').decode())")
Q="client_id=triagedeck-spa&response_type=code&scope=openid&code_challenge=$CC&code_challenge_method=S256"

# 已注册的 → 200，返回登录页
curl -s -o /dev/null -w '%{http_code}\n' \
  "https://auth.kevivian.com/realms/triagedeck/protocol/openid-connect/auth?$Q&redirect_uri=https%3A%2F%2Fapp.kevivian.com%2Fcallback"

# 未注册的 → 400 Invalid parameter: redirect_uri
curl -s "https://auth.kevivian.com/realms/triagedeck/protocol/openid-connect/auth?$Q&redirect_uri=https%3A%2F%2Fevil.example%2Fcallback" \
  | grep -o 'Invalid parameter: redirect_uri'
```

两条都对，才说明配置生效（第二条能报错，本身就是白名单在起作用的证据）。

**全新库**（首次 `--import-realm`）→ 直接改 `keycloak/realm-export.json` 的
`clients[clientId=triagedeck-spa]`：

```json
"redirectUris": [
  "https://app.kevivian.com/callback"
],
"webOrigins": [
  "https://app.kevivian.com"
],
"attributes": {
  "post.logout.redirect.uris": "https://app.kevivian.com/*"
}
```

> 建议保留原有 localhost 条目，方便本地开发与公网共用同一个 realm。

### 5.4 不要改的东西

| 配置 | 保持 | 原因 |
|---|---|---|
| `KEYCLOAK_JWK_SET_URI` | 容器内网 `http://keycloak:8080/...` | 验签不经过公网；隧道挂了 app 也照常启动 |
| `KC_ADMIN_BASE_URL` | `http://keycloak:8080` | 审计采集器调 Admin API，不需要公网 |
| 前端构建变量 | 不用动 | 运行期配置已覆盖 |

### 5.5 应用顺序

**正确顺序（有依赖关系，乱序会踩坑）：**

```bash
# 1) 先在 Zero Trust 加好两条 Public application（DNS 才会存在）
#    app -> HTTP://localhost:8080     auth -> HTTP://localhost:8082
# 2) 起隧道（Docker 一定要 --network host）
./scripts/cloudflare-tunnel.sh docker-run

# 3) 确认隧道真的能通（此时还是本地 issuer，登录会 401，但健康检查应 200）
curl -sS https://app.kevivian.com/actuator/health

# 4) 最后才叠加公网环境变量
#    先补 Keycloak 回跳地址（幂等，可提前跑）
./scripts/cloudflare-tunnel.sh keycloak-uris
docker compose -f docker-compose.yml -f docker-compose.public.yml up -d keycloak app

# 5) 验证
curl -sS https://app.kevivian.com/runtime-config.js      # keycloakUrl 应为 https://auth.kevivian.com
curl -sS https://app.kevivian.com/actuator/health
```

> ⚠️ **不要把第 4 步提前**。设了 `KC_HOSTNAME=https://auth.kevivian.com` 之后，
> 访问 `http://localhost:8082/admin` 会被 302 到 `https://auth.kevivian.com/admin`。
> 如果这时 DNS 还不存在（NXDOMAIN）或隧道是坏的，你就**既进不了本地管理台、也进不了公网管理台**。
> 先让 `https://auth.kevivian.com` 能打开，再改 `KC_HOSTNAME`。

回退本地管理台：

```bash
docker compose -f docker-compose.yml up -d keycloak   # 不带 overlay，KC_HOSTNAME 回到 localhost
```

---

## 6. 让隧道常驻

### 6.1 Linux（推荐，脚本生成 systemd unit）

```bash
./scripts/cloudflare-tunnel.sh install-service
systemctl status cloudflared-triagedeck.service
journalctl -u cloudflared-triagedeck.service -f
```

unit 内容要点：`Restart=on-failure`、以当前用户运行、只跑 `tunnel run`，不开放任何端口。

### 6.2 macOS（launchd）

`~/Library/LaunchAgents/com.cloudflare.triagedeck.plist`：

```xml
<?xml version="1.0" encoding="UTF-8"?>
<!DOCTYPE plist PUBLIC "-//Apple//DTD PLIST 1.0//EN"
  "http://www.apple.com/DTDs/PropertyList-1.0.dtd">
<plist version="1.0">
<dict>
  <key>Label</key><string>com.cloudflare.triagedeck</string>
  <key>ProgramArguments</key>
  <array>
    <string>/opt/homebrew/bin/cloudflared</string>
    <string>--config</string>
    <string>/Users/you/.cloudflared/config.yml</string>
    <string>--no-autoupdate</string>
    <string>tunnel</string>
    <string>run</string>
  </array>
  <key>RunAtLoad</key><true/>
  <key>KeepAlive</key><true/>
  <key>StandardOutPath</key><string>/tmp/cloudflared-triagedeck.log</string>
  <key>StandardErrorPath</key><string>/tmp/cloudflared-triagedeck.err.log</string>
</dict>
</plist>
```

```bash
launchctl load -w ~/Library/LaunchAgents/com.cloudflare.triagedeck.plist
```

### 6.3 放进 compose（可选，需要 Token 模式）

只有想"一个 `docker compose up` 全起"才这么做。注意 **容器内的 origin 不是 `localhost`**：

```yaml
  cloudflared:
    image: cloudflare/cloudflared:latest
    profiles: ["tunnel"]
    restart: unless-stopped
    command: tunnel --no-autoupdate run --token ${CLOUDFLARE_TUNNEL_TOKEN}
    depends_on:
      - app
```

该模式下 ingress 配在 Zero Trust Dashboard（`app` → `http://app:8080`，`auth` → `http://keycloak:8080`），
`CLOUDFLARE_TUNNEL_TOKEN` 只放 `.env`（已 gitignore）。macOS 上容器访问宿主机端口要用
`host.docker.internal`，不如直接跑宿主机省事，所以脚本默认不选这条路。

---

## 7. 验证清单

```bash
./scripts/cloudflare-tunnel.sh status
```

| # | 检查 | 命令 | 期望 |
|---|---|---|---|
| 1 | 隧道在线 | `cloudflared tunnel info triagedeck` | 至少 1 条连接 |
| 2 | 健康检查 | `curl -sS https://app.kevivian.com/actuator/health` | `{"status":"UP"}` |
| 3 | Keycloak 公网 | `curl -sS https://auth.kevivian.com/realms/triagedeck/.well-known/openid-configuration` | 返回 JSON，`issuer` 为 `https://auth.kevivian.com/realms/triagedeck` |
| 4 | 运行期配置 | `curl -sS https://app.kevivian.com/runtime-config.js` | `{"keycloakUrl":"https://auth.kevivian.com"}` |
| 5 | 浏览器登录 | 打开 `https://app.kevivian.com` | 跳到 `auth.kevivian.com`，登录后回到 `/callback` 并进入工作台 |
| 6 | 接口带 token | 登录后打开「活动告警」 | 列表有数据，不是 401 |
| 7 | 审计链路 | 登录/登出各一次，看「审计时间线」 | 出现 LOGIN / LOGOUT 记录 |
| 8 | AI 简报 | 告警详情点「生成简报」 | SSE 逐段输出（见 §9 关于 524） |

校验 token 的 `iss`（登录后从浏览器 Network 里复制 `access_token`）：

```bash
TOKEN='eyJ...'
python3 - "$TOKEN" <<'PY'
import base64, json, sys
p = sys.argv[1].split('.')[1]
print(json.loads(base64.urlsafe_b64decode(p + '=' * (-len(p) % 4)))['iss'])
PY
# 期望：https://auth.kevivian.com/realms/triagedeck
```

---

## 8. 安全加固

### 8.1 只让 Cloudflare 能进来

隧道本身不需要入站端口，但 compose 现在把端口发布到了 `0.0.0.0`。建议改成只绑回环
（`docker-compose.public.yml` 里对每个服务追加 `ports` 会**合并**，需在基础文件里直接改）：

```yaml
ports:
  - "127.0.0.1:8080:8080"   # app
  - "127.0.0.1:8082:8080"   # keycloak（宿主 8082 → 容器 8080）
  - "127.0.0.1:5432:5432"   # postgres
  - "127.0.0.1:19092:19092" # kafka EXTERNAL
```

> Keycloak 是 `宿主端口:容器 8080`。本环境宿主端口是 8082（由 `KEYCLOAK_HOST_PORT` 决定），
> 写成 `8081` 在 8081 被占用时会起不来。

### 8.2 Cloudflare 侧

| 项 | 设置 |
|---|---|
| SSL/TLS 模式 | **Full**（不要 Flexible，避免源站侧重定向混乱） |
| Always Use HTTPS | 开 |
| Minimum TLS | 1.2 |
| 缓存规则 | `/api/*`、`/realms/*`、`/runtime-config.js` 设为 Bypass |
| 速率限制 | 对 `/realms/triagedeck/protocol/openid-connect/token` 与 `/api/alerts/ingest` 各加一条 |
| 管理台保护 | Zero Trust → Access 建两个应用，仅保护 `auth.kevivian.com/admin` 与 `auth.kevivian.com/realms/master`，策略限本人邮箱 |

> ⚠️ **不要**把整个 `auth.kevivian.com` 套上 Access。SPA 要直接访问
> `/realms/triagedeck/...` 取 token，套上后 `fetch` 会被拦成登录页 HTML，表现为登录死循环。

### 8.3 Keycloak

- `start-dev` 只适合演示；长期公网运行换 `start` + `--http-enabled=true`（TLS 由 Cloudflare 终止）。
- Admin 密码、`KC_COLLECTOR_SECRET`、`CLOUDFLARE_TUNNEL_TOKEN` 只放 `.env` / 系统环境，不提交。
- `~/.cloudflared/*.json`、`cert.pem` 权限保持 `600`，不在仓库内。
- 不要为了排障把 `/actuator/**` 全开；当前只暴露 `health,info` 即可。

### 8.4 Token 泄漏了怎么办（必须做）

隧道 token 形如 `eyJhIjoi...`（base64 的 JSON，含 account tag、tunnel UUID、connector secret）。
**拿到 token 的人可以起一个 connector 接管这个隧道的全部流量**，看到进站的完整请求（含 cookie、
`Authorization` 头），也能把流量导到自己的机器上。所以它等价于一把私钥。

一旦 token 出现在聊天记录、终端回滚、CI 日志、截图里 —— 视为已泄漏：

1. Zero Trust → Networks → Tunnels → 点 `triagedeck` → **Refresh token**（或删掉重建）。
2. 旧 token 会立刻失效，正在跑的 connector 断线，重新用新 token 起。
3. 更新 `.env` 里的 `CLOUDFLARE_TUNNEL_TOKEN`，别复用旧值。
4. 顺手检查这个隧道有没有被加过不认识的 Public application（Routes 页）。

> 日常习惯：不要在命令行里 `--token <值>`，用脚本读 `.env` 后以 `TUNNEL_TOKEN` 环境变量传；
> 不要 `set -x`，不要把终端输出整段贴进 issue / 聊天。

---

## 9. 故障排查

| 现象 | 原因 | 处理 |
|---|---|---|
| 登录后跳回登录页，Network 里 `/api/*` 401 | 后端 `issuer` 仍是 `localhost`，与 token 的 `iss` 不一致 | 确认用 `docker-compose.public.yml` 启动，`docker compose exec app env \| grep KEYCLOAK_ISSUER_URI` |
| Keycloak 报 `Invalid parameter: redirect_uri` | SPA 客户端没有公网回跳地址 | §5.3 加 `https://app.kevivian.com/callback` |
| 浏览器控制台 CORS 报错（token 端点） | Web origins 缺 `https://app.kevivian.com` | §5.3 加 origin |
| `502 Bad Gateway` / Cloudflare 1033 | `cloudflared` 没运行，或 origin 容器没起 | `./scripts/cloudflare-tunnel.sh status`；`docker compose ps` |
| 页面能开，但登录页 502 | `CF_AUTH_ORIGIN` 指向了不存在的端口 | Keycloak 实际端口用 `KEYCLOAK_HOST_PORT` 对齐 |
| `524 A timeout occurred` | 源站 100 秒未返回首字节（AI 简报在等 LLM） | 该端点是"先算完再发 SSE"，LLM 慢就会 524；把 `AI_MODEL` 换成更快的模型/留空走回退规则，或缩短提示词 |
| SSE 中途断开 | Cloudflare 对长时间无数据连接有超时 | 保证流内持续有 `delta`；必要时在应用侧加 15–30s 心跳事件 |
| `route dns` 报 record already exists | 该主机名已有 A/AAAA/CNAME | Dashboard 删旧记录后跑 `dns` |
| 本地正常、公网 401，且 token 的 `iss` 是 localhost | 只起了隧道没改 Keycloak/后端 | §5.2 两条 `up -d` 必须带 `-f docker-compose.public.yml` |
| Keycloak 提示 `HTTPS required` | 未开启 `KC_PROXY_HEADERS=xforwarded`，Keycloak 把请求当 http | 加该变量并重启 keycloak |
| 管理台登录后无限重定向 | 把 Access 套在了整个 auth 主机上 | Access 只保护 `/admin`、`/realms/master` |
| 改了 `KC_HOSTNAME` 但地址没变 | 只改了 `.env`，compose 里 `KC_HOSTNAME` 写死用 `KEYCLOAK_HOST_PORT` | 用 `docker-compose.public.yml` 覆盖，`docker compose up -d keycloak` |

排障常用命令：

```bash
docker compose -f docker-compose.yml -f docker-compose.public.yml logs -f app keycloak
cloudflared tunnel info triagedeck
./scripts/cloudflare-tunnel.sh print-config
curl -sS -o /dev/null -w '%{http_code}\n' https://auth.kevivian.com/realms/triagedeck/.well-known/openid-configuration
```

Codespaces / Token 模式专属：

| 现象 | 原因 | 处理 |
|---|---|---|
| `token-run` 报 `failed to parse token` | 复制时带了 `--token` 或引号/换行 | `.env` 里只保留 `CLOUDFLARE_TUNNEL_TOKEN=eyJ...` |
| 报 `Provided Tunnel token is not valid.` | **最常见：把 Tunnel ID（UUID）当成了 token** | token 是 `eyJ...` 开头、约 150–200 字符；Tunnel ID 是 36 位 UUID。脚本现在会直接指出这一点 |
| Dashboard 显示 connector 在线，但访问 502 | **Docker 默认 bridge 网络的 `localhost` 指向容器自己** | 用 `./scripts/cloudflare-tunnel.sh docker-run`（带 `--network host`），或 Service 改填 `host.docker.internal:<端口>` |
| `docker exec cloudflared sh` 报 not found | cloudflared 镜像是 distroless，没有 shell | 用 `docker logs`，不要 `exec` |
| Dashboard 显示 connector 离线 | 容器内进程没起，或 token 失效/被轮换 | `docker logs cloudflared-triagedeck`；在 Dashboard 重新生成 token |
| 公网 502，但容器内 `curl localhost:8080` 正常 | Dashboard 的 Service 填了容器内部端口或主机名 | 按 `docker compose ps` 的宿主端口填，Keycloak 用 `8082` |
| 域名 NXDOMAIN / 访问无响应 | Routes → Public application 还没加，DNS 记录不存在 | Zero Trust → 隧道 → **Routes** → Public application 加两条 |
| Codespace 重建后隧道掉线 | 容器回收，`.env` 与进程都没了 | 重新 `npm`/`token-run`；长期运行换常开机器 |

---

## 10. 回滚

```bash
# 1) 停隧道
sudo systemctl disable --now cloudflared-triagedeck.service   # Linux
# macOS: launchctl unload -w ~/Library/LaunchAgents/com.cloudflare.triagedeck.plist
# Codespaces / 前台运行：Ctrl-C，或 pkill -f 'cloudflared.*tunnel run'

# 2) 回到本地编排
docker compose -f docker-compose.yml up -d keycloak app

# 3) 删隧道
./scripts/cloudflare-tunnel.sh teardown        # 模式 A
# 模式 B：到 Zero Trust -> Networks -> Tunnels 删除 triagedeck，
#        并在 Cloudflare DNS 删除 app / auth 两条 CNAME（Dashboard 删隧道时通常会提示一并删）
```

Keycloak 的 realm 数据在 PostgreSQL 里，改回 `localhost` 不会丢账号；但 Admin Console 里加的
公网 redirect URI 若想删，需要手工移除。

---

## 11. 本次需要人工确认/执行的改动

| 文件 / 位置 | 改动 | 谁执行 |
|---|---|---|
| `scripts/cloudflare-tunnel.sh` | 新增，支持模式 A（本地 config）与模式 B（Token） | 已提交 |
| `docs/ops/cloudflare-tunnel.md` | 新增（本文件） | 已提交 |
| `.env.example` | 增加 `CLOUDFLARE_TUNNEL_TOKEN=` 占位 | 已提交 |
| `.env` | 填 `CLOUDFLARE_TUNNEL_TOKEN=eyJ...`（本地，gitignored） | 人工 |
| Cloudflare Zero Trust | 建 tunnel `triagedeck` + 两条 Public application 路由（`app`→8080，`auth`→8082） | 人工（浏览器） |
| `docker-compose.public.yml` | 新增的叠加文件（已提交），内容见 §5.2 | 已提交 |
| `keycloak/realm-export.json` 或 Admin Console | 加公网 redirect URI / web origin / post-logout | 人工（Admin Console 对已导入的库） |
| `docker-compose.yml` 端口绑定 | 改为 `127.0.0.1:...`（建议，非必须） | 人工 |
| Cloudflare Dashboard | SSL=Full、Always HTTPS、缓存 Bypass、可选 Access 保护 admin | 人工 |

> 未改动任何 DDL、接口契约与依赖清单；模式 A 的隧道凭证落在 `~/.cloudflared`（仓库外），
> 模式 B 的 token 只落在 `.env`（已 gitignore）。

---

## 12. Codespaces 停止再启动后的恢复

### 12.1 什么会丢，什么不会丢

Codespaces 停止时容器被销毁，只有 `/workspaces` 可靠保留。

| 东西 | 位置 | 停止后 | 说明 |
|---|---|---|---|
| `cloudflared` 可执行文件 | `/usr/local/bin` | ❌ 丢 | 用 dpkg 装的，容器内 |
| docker 容器（app/keycloak/postgres/…） | docker daemon | ❌ 丢 | 重新 `up -d` 即可 |
| cloudflared 隧道容器 | docker daemon | ❌ 丢 | 重新 `docker-run` |
| `~/.cloudflared/*` | 家目录 | ❌ 丢 | Token 模式本来就不需要 |
| `.env`（含 token） | `/workspaces` | ✅ 保留 | 前提是已经写进去了 |
| docker 数据卷（PostgreSQL 数据） | docker volume | ⚠️ 通常保留 | 若被清掉，Flyway 会重建表，但账号/审计数据丢失 |
| Cloudflare 隧道 + Routes | Cloudflare 云端 | ✅ 保留 | **不用重做** |
| Keycloak realm 与客户端配置 | PostgreSQL | ✅ 保留 | 随数据卷 |

> 关键结论：**Cloudflare 后台那两条 Routes 是一次性的，重启后不用管**；
> 要做的只有「装 cloudflared + 起容器 + 起隧道」三件事。

### 12.2 一键恢复

```bash
./scripts/codespace-resume.sh --public --tunnel
```

它按顺序做六件事，任何一步失败都会明确报错：

1. 等待 docker daemon（docker-in-docker 启动慢，最多等 60s）。
2. 检查 `cloudflared`，不在就自动用 `install-cloudflared` 装回来。
3. 检查 `.env` 里有没有 `CLOUDFLARE_TUNNEL_TOKEN`。
4. `docker compose up -d`（`--public` 时叠加 `docker-compose.public.yml`）。
5. 轮询 `app` 与 `keycloak` 实际端口，最多等 180s。
6. `--tunnel` 时前台起隧道（`--network host`）。

> 默认会启用 **kafka** 与 **redis** 两个 profile，因为：
>
> | profile | 不起会怎样 |
> |---|---|
> | `kafka` | app 启动即崩：`No resolvable bootstrap urls given in bootstrap.servers`（默认连 `kafka:9092`） |
> | `redis` | `/actuator/health` 里 redis 组件 DOWN → 整体 **503**，容器一直显示 `unhealthy` |
>
> 两个都是本仓库的实际依赖，不要用 `--no-kafka --no-redis` 除非明确知道自己改了配置。

常用组合：

```bash
./scripts/codespace-resume.sh                      # 只恢复容器，之后自己起隧道
./scripts/codespace-resume.sh --public             # 公网模式（改 issuer 为 auth.kevivian.com）
./scripts/codespace-resume.sh --public --tunnel    # 公网模式 + 直接起隧道，最常用
```

### 12.3 手动步骤（等价）

```bash
# 1. cloudflared
./scripts/cloudflare-tunnel.sh install-cloudflared

# 2. 容器
docker compose -f docker-compose.yml -f docker-compose.public.yml up -d

# 3. Keycloak 回跳地址（幂等，已加过则跳过）
./scripts/cloudflare-tunnel.sh keycloak-uris

# 4. 隧道
docker stop nifty_fermi 2>/dev/null || true   # 清掉上次残留的旧容器
./scripts/cloudflare-tunnel.sh docker-run

# 5. 验证
./scripts/cloudflare-tunnel.sh status
curl -sS https://app.kevivian.com/actuator/health
```

### 12.4 重启后常见问题

| 现象 | 原因 | 处理 |
|---|---|---|
| `docker info` 报连不上 | docker-in-docker 还没起完 | 等 30–60s，或重跑 `codespace-resume.sh` |
| `cloudflared: command not found` | 容器重建，dpkg 包没了 | `./scripts/cloudflare-tunnel.sh install-cloudflared` |
| token 没了 | 之前没写进 `.env`，只写在命令行里 | 重新复制 token 写进 `.env`；命令行和聊天里的都算泄漏 |
| 隧道起来但 502 | 又用了 `docker run` 默认 bridge | 用 `docker-run`（带 `--network host`） |
| PostgreSQL 数据没了 | 数据卷被清 | 数据库重建为空表，需重新导入 realm 与造数 |
| app 起来又退出，日志 `No resolvable bootstrap urls` | 没起 kafka（它是 profile 服务） | 用 `codespace-resume.sh`（默认带 `--profile kafka`） |
| app 显示 `unhealthy`、`/actuator/health` 返回 503 | health 里 redis 组件 DOWN | 用 `codespace-resume.sh`（默认带 `--profile redis`），或 `docker compose --profile redis up -d` |
| 端口变了（8080→其他） | Codespaces 端口转发冲突 | `docker compose ps` 看实际映射，必要时改 `KEYCLOAK_HOST_PORT` |

### 12.5 想让它开机自动恢复（可选）

`.devcontainer/devcontainer.json` 的 `postStartCommand` 已经会跑 `scripts/setup-env.sh`。
如果希望每次启动自动装 cloudflared，可以在该脚本末尾加：

```bash
if ! command -v cloudflared >/dev/null 2>&1; then
  bash "${REPO_ROOT}/scripts/cloudflare-tunnel.sh" install-cloudflared || true
fi
```

> 不建议把「起容器 + 起隧道」也塞进 `postStartCommand`：`cloudflared` 是前台进程，
> 放进去会阻塞启动；而且启动即暴露公网并不总是你想要的。手动跑 `codespace-resume.sh` 更可控。
