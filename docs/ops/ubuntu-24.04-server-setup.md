# Ubuntu 24.04 LTS 服务器搭建手册

> ⚠️ **现状（2026-12-03）**：`compose.server.yml` 已入库并由 CD 下发，**不要**再按 §4.3 在服务器上手写；
> `compose.debug.yml` 已删除。当前 Compose 只有两份：`docker-compose.yml`（手工启动）与
> `compose.server.yml`（服务器/CD，include 前者），用法见 [cd-deployment.md](./cd-deployment.md) §0。
>
> 适用：在 Ubuntu 24.04 LTS 单机上运行 TriageDeck Compose 栈。
> **公网入口（2026-12-03 起）：nginx 单域名 HTTPS `https://app.kevivian.com`**，
> 见 [reverse-proxy.md](./reverse-proxy.md)；Cloudflare Tunnel 已停用（§6 仅保留历史）。
> Codespace 验证和后续 GitHub Actions 自动发布流程见 [deployment-runbook.md](./deployment-runbook.md)。

## 0. 先确认用途和风险

本仓库 Compose 栈包含 Spring Boot app、PostgreSQL、Keycloak、Kafka 和 Redis。个人演示或少量并发可先尝试 **4 核 4 GB**，但内存余量有限；更建议 **4 核 8 GB**。3 Mbps 可用于低流量页面/API，较大下载和并发会受带宽限制。

**当前 Compose 中 Keycloak 使用 `start-dev`。本手册可用于个人验证/低风险演示环境搭建，不等同于生产安全加固。** 在接收真实用户或敏感数据前，需先按 Keycloak 官方生产模式要求调整启动模式、代理/TLS、安全配置和凭据，并做安全审查。

Compose 明确声明的持久卷是 PostgreSQL 的 `pgdata`。当前 Compose 没有为 Kafka 声明命名数据卷；在依赖 Kafka 消息长期留存前，应单独确认 broker 数据目录和持久化策略。

## 1. 云服务器控制台准备

创建 Ubuntu 24.04 LTS x86_64 实例，并在云平台防火墙/安全组设置：

- 入站只允许 SSH（默认 TCP 22；如果改了 SSH 端口，要同步更新规则）。
- SSH 尽可能限制为自己的管理 IP。
- **不要开放** 8080、8081/8082、5432、6379、19092 等应用和基础服务端口；Cloudflare Tunnel 由服务器发起出站连接。
- 确认可用磁盘空间、月流量上限、备份/快照费用及公网 IP 状态。

记录服务器公网 IP 和 SSH 用户。首次登录示例：

```bash
ssh ubuntu@SERVER_PUBLIC_IP
```

使用云厂商控制台提供的默认用户/密钥替换示例值。先确保密钥登录成功，再考虑关闭 SSH 密码认证；不要在唯一 SSH 会话中直接改防火墙或 sshd 配置。

## 2. 首次登录与系统更新

```bash
sudo apt update
sudo apt full-upgrade -y
sudo apt install -y ca-certificates curl git
sudo timedatectl set-timezone Asia/Shanghai
timedatectl status
```

如果服务器不在中国时区，将 `Asia/Shanghai` 改成合适的 IANA 时区。

建议创建专用部署账号：

```bash
sudo adduser deploy
sudo usermod -aG sudo deploy
```

把管理员公钥添加到 `deploy` 的 `~/.ssh/authorized_keys`，从新的终端测试 `ssh deploy@SERVER_PUBLIC_IP` 和 `sudo` 后再继续。之后用 `deploy` 操作服务。

安装并启用 UFW 可作为额外防护：

```bash
sudo apt install -y ufw
sudo ufw allow OpenSSH
sudo ufw enable
sudo ufw status verbose
```

如 SSH 使用非标准端口，先放行该端口再启用 UFW。Docker 发布端口可能绕过 UFW 的常规规则，因此还要遵循 §4 的 loopback 绑定，并在云平台防火墙中保持服务端口关闭。

## 3. 安装 Docker Engine 和 Compose v2

使用 Docker 官方 Ubuntu APT 仓库安装 Docker Engine、Buildx 和 Compose 插件：

```bash
sudo install -m 0755 -d /etc/apt/keyrings
sudo curl -fsSL https://download.docker.com/linux/ubuntu/gpg \
  -o /etc/apt/keyrings/docker.asc
sudo chmod a+r /etc/apt/keyrings/docker.asc
echo "deb [arch=$(dpkg --print-architecture) signed-by=/etc/apt/keyrings/docker.asc] https://download.docker.com/linux/ubuntu noble stable" \
  | sudo tee /etc/apt/sources.list.d/docker.list >/dev/null
sudo apt update
sudo apt install -y docker-ce docker-ce-cli containerd.io docker-buildx-plugin docker-compose-plugin
sudo systemctl enable --now docker
```

验证：

```bash
docker --version
docker compose version
sudo docker run --rm hello-world
```

Compose 文件使用 `!reset` / `!override` 标签重设服务字段，需要 Docker Compose v2.24.4 或更新版本。

若希望 `deploy` 用户不加 `sudo` 执行 Docker：

```bash
sudo usermod -aG docker deploy
```

退出并重新 SSH 登录后再执行 `docker info`。注意：`docker` 组成员实质上具有接近 root 的权限，只给可信管理员，不能给普通应用账号。

## 3.1 安装 nginx 与 certbot（公网 HTTPS 入口）

浏览器只访问统一域名，由 nginx 终结 TLS 并反代到 app/keycloak（见
[reverse-proxy.md](./reverse-proxy.md)）：

```bash
sudo apt install -y nginx certbot
sudo systemctl enable --now nginx
```

腾讯云安全组放行 **80/TCP、443/TCP**；域名 A 记录指向公网 IP。栈起来之后执行：

```bash
cd /opt/triagedeck
sudo ./scripts/install-reverse-proxy.sh --domain app.kevivian.com --email you@example.com --prune-legacy
```

脚本会申请证书、安装 site/snippet、`nginx -t` 后 reload。

## 4. 部署目录、环境变量和服务器专用 Compose 覆盖

### 4.1 获取仓库

以下操作以 `deploy` 用户执行：

```bash
sudo install -d -o deploy -g deploy /opt/triagedeck
git clone https://github.com/kuiwa/TriageDeck.git /opt/triagedeck
cd /opt/triagedeck
```

如果仓库是私有的，使用 SSH deploy key 或其他受控 Git 凭据；不要把凭据写进 clone URL。

### 4.2 创建运行配置

```bash
cp .env.example .env
chmod 600 .env
nano .env
```

至少设置强随机且彼此独立的：

- `POSTGRES_PASSWORD`
- `KEYCLOAK_ADMIN_PASSWORD`
- `KC_DEMO_ADMIN_PASSWORD`、`KC_DEMO_OPERATOR_PASSWORD`、`KC_DEMO_VIEWER_PASSWORD`
- `KC_COLLECTOR_SECRET`
- `CLOUDFLARE_TUNNEL_TOKEN`
- `KEYCLOAK_HOST_PORT`（建议从 `8081` 开始，确保端口未占用）
- `TRIAGEDECK_IMAGE_TAG`（首次临时可用 `latest`；启用 SHA 标签发布后改用提交 SHA）

公网运行时会叠加 `docker-compose.public.yml`，由它设置公网 issuer。不要打印 `.env`、提交 `.env`，或将密钥放进 GitHub workflow 日志。

### 4.3 创建 `compose.server.yml`

这个覆盖文件将应用切换为 GHCR 镜像、设置容器重启策略，并把宿主机端口限制到 loopback。PostgreSQL、Redis 和 Kafka 不发布宿主机端口；容器之间仍通过 Compose 网络通信。

```bash
cat >compose.server.yml <<'EOF'
services:
  app:
    image: ghcr.io/kuiwa/triagedeck:${TRIAGEDECK_IMAGE_TAG:?set TRIAGEDECK_IMAGE_TAG}
    build: !reset null
    ports: !override
      - "127.0.0.1:8080:8080"
    restart: unless-stopped
  keycloak:
    ports: !override
      - "127.0.0.1:${KEYCLOAK_HOST_PORT:-8081}:8080"
    restart: unless-stopped
  postgres:
    ports: !override []
    restart: unless-stopped
  kafka:
    ports: !override []
    restart: unless-stopped
  redis:
    ports: !override []
    restart: unless-stopped
EOF
chmod 600 compose.server.yml
```

`!override` 需要 §3 所述 Compose 版本。不要删掉 loopback IP：`127.0.0.1` 绑定可避免 app/Keycloak 端口直接监听公网网卡。

定义后续复用的 Compose 命令：

```bash
cd /opt/triagedeck
dc() {
  docker compose \
    -f docker-compose.yml \
    -f docker-compose.public.yml \
    -f compose.server.yml \
    --profile kafka \
    --profile redis \
    "$@"
}
```

Kafka 和 Redis 两个 profile 都要启用：Kafka 承载消息链路，Redis 当前也参与 app 健康检查。
`dc` 函数只在当前 shell 中有效；重新 SSH 登录或另开终端后，需要重新定义。

在当前终端设置和 `.env` 相同的 Keycloak 主机端口，供后续本机 `curl` 检查使用；Compose 自身会读取 `.env`：

```bash
export KEYCLOAK_HOST_PORT=8081
```

如果 `.env` 使用其他端口，这里也要改成同一个值。

### 4.4 TCR 认证和镜像拉取（2026-12-16 起；GHCR 为历史）

> ADR-0072 后服务器镜像来源改为腾讯云 TCR 个人版，`compose.server.yml` 使用 `.env` 中必填的
> `TRIAGEDECK_IMAGE_REPOSITORY=<TCR_REGISTRY>/<TCR_NAMESPACE>/triagedeck`。
> 完整配置与 Gitee Go 步骤见 [`git-hosting-failover.md`](./git-hosting-failover.md)。

先确认 TCR 镜像可拉取（私有仓库需**以部署用户 `deploy`** 登录；公开仓库可跳过登录）：

```bash
sudo -iu deploy
docker login <TCR_REGISTRY> --username=<TCR_USERNAME>
# 交互输入 TCR 访问凭证密码；收紧权限：
chmod 700 ~/.docker && chmod 600 ~/.docker/config.json
```

服务器 `.env` 只需 `TRIAGEDECK_IMAGE_REPOSITORY=<TCR_REGISTRY>/<TCR_NAMESPACE>/triagedeck`，无需配置 `TCR_USERNAME`/`TCR_PASSWORD`（这两个只用于 GitHub Actions Secrets；Gitee Go 使用「凭证管理」中的 Docker Registry 凭据）。

```bash
cd /opt/triagedeck
export TRIAGEDECK_IMAGE_TAG=COMMIT_SHA_HERE
repo="$(sed -n 's/^TRIAGEDECK_IMAGE_REPOSITORY=//p' .env)"
docker pull "$repo:$TRIAGEDECK_IMAGE_TAG"
```

**历史（2026-12-03 GHCR 方案）**：旧链路使用 `ghcr.io` / `ghcr.dockerproxy.net`，因服务器到 GitHub 容器 CDN 反复 reset 才改用代理；
该方案已由 TCR 取代。若临时需要回到 GHCR 代理，需在 `.env` 设置 `TRIAGEDECK_IMAGE_REPOSITORY` 与
`TRIAGEDECK_CANONICAL_REGISTRY=ghcr.io`，并验证 SHA tag 可拉取。

不要用 `cat .env` 或 `env` 输出环境变量来排障。

## 5. 首次启动与本地验证

先启动 PostgreSQL：

```bash
dc up -d --wait postgres
```

Keycloak 使用 PostgreSQL 中独立的 `keycloak` 数据库。首次使用全新 `pgdata` 时创建一次；如果该数据库已存在则跳过：

```bash
dc exec -T postgres psql -U triagedeck -d postgres \
  -c "CREATE DATABASE keycloak OWNER triagedeck"
```

启动全部服务并等待：

```bash
dc up -d --wait --wait-timeout 420 postgres keycloak kafka redis app
dc up -d kafka-init
dc logs --tail=100 kafka-init
dc ps
```

启动后检查：

```bash
curl -fsS http://127.0.0.1:8080/actuator/health
curl -fsS "http://127.0.0.1:${KEYCLOAK_HOST_PORT:-8081}/realms/triagedeck/.well-known/openid-configuration"
docker stats --no-stream
```

预期 app health 为 `UP`，Keycloak discovery 返回 OIDC JSON。初次启动较慢时检查：

```bash
dc ps
dc logs --tail=150 app
dc logs --tail=150 keycloak
dc logs --tail=100 kafka
```

`kafka-init` 会在 Kafka profile 下创建 topic，成功后以已退出的 one-shot 容器状态显示，这是正常的。

## 6. Cloudflare Tunnel 常驻运行（已停用，仅历史）

> 当前生产公网入口是 nginx，见 [reverse-proxy.md](./reverse-proxy.md)。本节不用于新服务器搭建。

### 6.1 配置 Cloudflare 路由

在 Cloudflare Zero Trust 创建**服务器专用** Named Tunnel/connector，并配置两条 Public Hostname 路由：

| 主机名 | Service 类型 | Service URL |
|---|---|---|
| `app.kevivian.com` | HTTP | `127.0.0.1:8080` |
| `auth.kevivian.com` | HTTP | `127.0.0.1:<KEYCLOAK_HOST_PORT>` |

将新 Tunnel Token 写到服务器 `/opt/triagedeck/.env` 的 `CLOUDFLARE_TUNNEL_TOKEN`。切换域名路由时确认 Codespace 旧路由不会继续指向旧服务。不要把同一个 token 放进多个不受控环境；泄露后在 Cloudflare 后台轮换。

### 6.2 安装并启用 systemd 服务

```bash
cd /opt/triagedeck
./scripts/cloudflare-tunnel.sh install-cloudflared
./scripts/cloudflare-tunnel.sh install-service
sudo systemctl status cloudflared-triagedeck.service
```

仓库脚本的 Token 模式会把 token 保存到 `/etc/cloudflared/triagedeck.env`（权限 `600`），并启用 `cloudflared-triagedeck.service`。若 Tunnel 名不是 `triagedeck`，需按实际名称检查对应的 systemd unit 和 env 文件。

查看服务日志：

```bash
sudo journalctl -u cloudflared-triagedeck.service -n 100 --no-pager
```

### 6.3 公网和登录检查

```bash
curl -fsS https://app.kevivian.com/actuator/health
curl -fsS https://auth.kevivian.com/realms/triagedeck/.well-known/openid-configuration
```

浏览器验证登录、刷新、退出。确认 OIDC discovery 的 `issuer` 是：

```text
https://auth.kevivian.com/realms/triagedeck
```

若登录后 401/循环跳转，按 [cloudflare-tunnel.md](./cloudflare-tunnel.md) 检查 `docker-compose.public.yml` 是否叠加、Keycloak hostname/proxy headers 和 SPA redirect URI/web origin。需要补回跳配置时执行 `./scripts/cloudflare-tunnel.sh keycloak-uris`。

## 7. 重启、升级、回滚与备份

### 7.1 重启和开机恢复

服务器 Compose 覆盖已为长运行容器设置 `restart: unless-stopped`；Docker 服务也已设置开机启动。重启后检查：

```bash
sudo systemctl is-enabled docker
dc ps
sudo systemctl is-active cloudflared-triagedeck.service
```

如环境/配置变更导致容器没有恢复：

```bash
cd /opt/triagedeck
dc up -d --wait --wait-timeout 420 postgres keycloak kafka redis app
dc up -d kafka-init
```

#### 当前服务器：临时调试 Compose 覆盖

上面的自动恢复说明适用于按 §4.3 创建的标准 `compose.server.yml`。当前调试服务器另有本地文件 `/opt/triagedeck/compose.debug.yml`；App、Keycloak 和 Postgres 当前检查到的 Docker 重启策略为 `no`，且 Docker `live-restore=false`，所以 Docker 服务重启或系统重启后，容器不会自动启动。UFW 和 SSH 配置会保留。

在自动部署完成前，手动恢复必须同时指定基础文件和调试覆盖文件；只用基础 Compose 文件可能重新发布 Postgres 的 `5432` 端口：

```bash
cd /opt/triagedeck
docker compose -f docker-compose.yml -f compose.debug.yml \
  --profile kafka --profile redis up -d
```

下一次 `main` 合并且 CI 成功后，GitHub CD 会切换到标准 `compose.server.yml`，不再叠加 `compose.debug.yml`；这会为长运行容器设置 `restart: unless-stopped`，并将 Keycloak 和 App 端口限制到 loopback。切换完成后，按标准 Compose 文件组合操作。调试端口的临时开放范围和关闭条件见 [server-security-hardening.md](./server-security-hardening.md)。

### 7.2 自动部署与手动恢复

2026-12-16 起（ADR-0072）日常由 Gitee Go 在 `main` push 后测试、构建并推送 TCR，再调用服务器 `triagedeck-deploy` / `deploy-server.sh` 部署；GitHub Actions `cd.yml` 仅在 `workflow_dispatch` 手动触发时作为备用发布。自动部署会等待 Compose 服务健康并校验本机 App health 与容器内 OIDC issuer；失败时恢复部署前的 App 镜像。前提配置见 [`git-hosting-failover.md`](./git-hosting-failover.md)；旧 GitHub CD 说明见 [cd-deployment.md](./cd-deployment.md)。

自动部署不可用时，可在服务器手动更新。优先使用提交 SHA，不要只依赖可变的 `latest`：

```bash
cd /opt/triagedeck
sed -i 's/^TRIAGEDECK_IMAGE_TAG=.*/TRIAGEDECK_IMAGE_TAG=COMMIT_SHA_HERE/' .env
export TRIAGEDECK_IMAGE_TAG=COMMIT_SHA_HERE
docker pull "ghcr.io/kuiwa/triagedeck:${TRIAGEDECK_IMAGE_TAG}"
dc up -d --wait --wait-timeout 420 postgres keycloak kafka redis app
dc run --rm kafka-init
curl -fsS http://127.0.0.1:8080/actuator/health
```

更新前记录当前运行的 App 镜像 SHA。健康检查失败时，将 `.env` 的 `TRIAGEDECK_IMAGE_TAG` 恢复为该 SHA，再执行 `dc up -d --wait --wait-timeout 420 postgres keycloak kafka redis app`。CD 自动恢复只切换 App 镜像，不会回滚 Flyway schema 或业务数据；升级前应确认备份可用。

### 7.3 PostgreSQL 备份

至少备份业务库 `triagedeck` 和 Keycloak 库 `keycloak`，备份文件应复制到服务器以外的安全位置：

```bash
BACKUP_DIR="$HOME/triagedeck-backups"
mkdir -m 700 -p "$BACKUP_DIR"
set -e
BACKUP_TS=$(date -u +%Y%m%dT%H%M%SZ)
dc exec -T postgres pg_dump -U triagedeck triagedeck \
  >"$BACKUP_DIR/triagedeck-$BACKUP_TS.sql"
dc exec -T postgres pg_dump -U triagedeck keycloak \
  >"$BACKUP_DIR/keycloak-$BACKUP_TS.sql"
chmod 600 "$BACKUP_DIR"/*.sql
```

数据库备份包含敏感数据，应加密后传到服务器以外的安全位置。建立定期备份、保留策略和恢复演练。不要把备份或 `.env` 放入公开 Git 仓库。

### 7.4 停止和数据保留

```bash
dc down
```

不要执行 `dc down -v`，否则会删除 PostgreSQL 等 Compose 管理的数据卷。磁盘损坏、误删实例或云账号故障仍可能导致数据丢失，因此需要离机备份。

## 8. 日常监控和故障定位

```bash
free -h
df -h
docker stats --no-stream
dc ps
dc logs --tail=100 app
sudo systemctl status cloudflared-triagedeck.service
```

- app health 503：检查 Redis profile 和 `dc logs app`。
- 公网 530：检查 Tunnel systemd 状态、Zero Trust hostname route、origin 端口及本地 health。
- 容器退出码 137 或被 OOMKilled：检查可用内存；4 GB 机器需考虑升配，swap 只能缓冲短暂峰值，不能代替内存。
- 数据库错误：确认 `pgdata` 未被删除、数据库密码一致且磁盘空间充足。
- SSH 仍可用但服务未恢复：执行 `dc ps`、`dc logs`；修复后用 `dc up -d` 恢复。
