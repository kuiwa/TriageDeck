# TriageDeck 部署操作手册

> **2026-12-16 更新（ADR-0072）**：日常发布已切到 Gitee Go + 腾讯云 TCR，GitHub Actions 仅作手动备用发布；本文中的 GHCR/Codespace 内容保留为历史与排障参考，当前配置与切换步骤以 [`git-hosting-failover.md`](./git-hosting-failover.md) 和 [`cd-deployment.md`](./cd-deployment.md) 为准。
>
> ⚠️ **现状（2026-12-03）**：Compose 只剩两份——`docker-compose.yml`（手工启动）与 `compose.server.yml`
> （服务器/CD，include 前者，`-f compose.server.yml` 一个参数即可）。本文中的 `compose.debug.yml`、
> `docker-compose.public.yml` 与 `--profile` 写法均已过期，以 [cd-deployment.md](./cd-deployment.md) 为准。
>
> 目标：提供 GitHub Codespace 验证（方案 B）和自有服务器自动部署（方案 D）的操作说明。
> CD 在 `main` 的 CI 成功后发布提交 SHA 镜像并通过 SSH 部署；部署等待本地容器健康，并在容器网络内校验 Keycloak OIDC issuer 与 App 的 `KEYCLOAK_ISSUER_URI` 一致；公网可达性只记录日志，不作为回滚依据。部署失败时会恢复先前运行的 App 镜像。
> Cloudflare Tunnel 当前**已停用**（用户因延迟要求停用），不属于 CD 必需项；公网入口现在是 nginx 单域名 HTTPS：
> `https://app.kevivian.com`，见 [reverse-proxy.md](./reverse-proxy.md)。
> Ubuntu 24.04 LTS 服务器从零搭建步骤详见 [ubuntu-24.04-server-setup.md](./ubuntu-24.04-server-setup.md)。

## 1. 部署路线

| 阶段 | 方案 | 用途 |
|---|---|---|
| 验证环境 | B：Codespace 拉取 GHCR 镜像并用 Compose 启动依赖 | 验证发布镜像、公网访问和登录流程 |
| 服务器 | D：自有服务器运行 Compose，GitHub Actions 通过 SSH 部署 | Codespace 回收后仍可持续在线 |

服务器自动部署采用 **SSH 部署**：GitHub-hosted Actions 通过受限 SSH 凭据触发服务器更新，不必让服务器长期持有 GitHub Runner。自托管 Runner 可作为备选，见 §5.3。

## 2. 方案 B：在 Codespace 使用 GHCR 镜像

### 2.1 前置条件

- Codespace 已打开本仓库，Docker daemon 和 Compose v2 可用。
- 根目录 `.env` 已配置真实口令。新环境可从模板开始：

  ```bash
  cd /workspaces/TriageDeck
  cp .env.example .env
  ```

  用编辑器填写 `POSTGRES_PASSWORD`、`KEYCLOAK_ADMIN_PASSWORD`、三个 `KC_DEMO_*_PASSWORD` 和 `KC_COLLECTOR_SECRET`。不要提交 `.env`，也不要把密钥贴进命令或聊天。
- `KEYCLOAK_HOST_PORT` 必须与实际可用端口一致。本 Codespace 使用 `8082`；如果端口不同，需同步检查公网入口 origin（Tunnel 当前已停用，见 [cd-deployment.md](./cd-deployment.md) §6）。
- Cloudflare Zero Trust 中的两条 Public Hostname 路由（`app.kevivian.com` / `auth.kevivian.com`）属于历史配置；Tunnel 当前已停用，不作为 CD 验收项。

### 2.2 拉取应用镜像

先尝试拉取：

```bash
docker pull ghcr.io/kuiwa/triagedeck:latest
```

若提示无权限，登录 GHCR。使用具有 `read:packages` 权限的 PAT，在交互提示处输入，不要把 PAT 写入命令：

```bash
docker login ghcr.io -u YOUR_GITHUB_USERNAME
```

再执行 `docker pull`。不要在文档、仓库或终端记录中保存 PAT。

### 2.3 覆盖 Compose 的源码构建设置

仓库默认 Compose 的 `app` 服务使用 `build: .`。下面的临时覆盖文件改为运行 GHCR 镜像，不会修改仓库文件：

```bash
cat >/tmp/triagedeck-ghcr.override.yml <<'EOF'
services:
  app:
    image: ghcr.io/kuiwa/triagedeck:latest
    build: !reset null
EOF
```

在当前终端设置 Compose 命令数组，后面的命令都使用它：

```bash
cd /workspaces/TriageDeck
COMPOSE=(docker compose
  -f docker-compose.yml
  -f docker-compose.public.yml
  -f /tmp/triagedeck-ghcr.override.yml
  --profile kafka
  --profile redis)
```

Kafka 和 Redis profile 都要启用：Kafka 用于消息链路；当前应用的健康检查也包含 Redis。

### 2.4 启动并验证

如果这是一个全新的 PostgreSQL 数据卷，先启动 PostgreSQL，并为 Keycloak 创建单独数据库（已有 `keycloak` 数据库则跳过这一步）：

```bash
"${COMPOSE[@]}" up -d --wait postgres
docker compose exec postgres psql -U triagedeck -d postgres \
  -c "CREATE DATABASE keycloak OWNER triagedeck"
```

仓库的交互式 `scripts/start-stack.sh` 会自动检查并创建该数据库；上面的手动步骤用于本手册的 GHCR image override 启动方式。

启动全部服务：

```bash
"${COMPOSE[@]}" up -d
"${COMPOSE[@]}" ps
curl -fsS http://localhost:8080/actuator/health
curl -fsS http://localhost:8082/realms/triagedeck/.well-known/openid-configuration
```

预期：

- `postgres`、`keycloak`、`kafka`、`redis`、`app` 显示运行/健康；`kafka-init` 完成后可退出。
- app 健康检查返回 `{"status":"UP",...}`。
- Keycloak discovery JSON 中 `issuer` 为 `https://app.kevivian.com/realms/triagedeck`。

如果 app 不是 healthy，先看日志和各容器状态：

```bash
"${COMPOSE[@]}" ps
"${COMPOSE[@]}" logs --tail=150 app
"${COMPOSE[@]}" logs --tail=100 redis
```

公网烟测：

```bash
curl -fsS https://app.kevivian.com/actuator/health
curl -fsS https://app.kevivian.com/realms/triagedeck/.well-known/openid-configuration
```

浏览器打开 `https://app.kevivian.com`，实际验证登录、页面刷新和退出。Keycloak 根路径返回 HTTP 302 可以是正常重定向；用 OIDC discovery URL 判断 realm 是否可用。

### 2.5 启动 Cloudflare Tunnel（当前停用，仅保留历史说明）

> 用户已要求暂时停用 Tunnel（延迟原因）；本节仅用于需要恢复时的历史参考，不属于 CD 流程。

如果 Codespace 本身负责运行 Tunnel，使用仓库脚本：

```bash
./scripts/cloudflare-tunnel.sh token-run
```

让该命令在一个终端保持运行，再开另一个终端运行公网烟测。Tunnel Token 放在 `.env` 的 `CLOUDFLARE_TUNNEL_TOKEN`，不要作为命令行参数传入。

如果 Tunnel Token 曾被贴到聊天、提交到仓库或打印进公开日志，应先在 Cloudflare 后台轮换，再更新 `.env`。

Codespace 可能休眠或被回收，Tunnel 和 Docker 数据也可能随之中断或丢失。若域名仍可访问，可能是另一个 connector 正在服务；判断以实际公网烟测和 Cloudflare Zero Trust 的 Tunnel 状态为准。Codespace 只适合验证，不作为长期生产主机。

### 2.6 更新与停止

新镜像发布后更新 app：

```bash
"${COMPOSE[@]}" pull app
"${COMPOSE[@]}" up -d --no-build app
curl -fsS http://localhost:8080/actuator/health
```

停止服务但保留 Docker volumes：

```bash
"${COMPOSE[@]}" down
```

不要添加 `-v`：它会删除 Compose 管理的数据卷。Codespace 被删除或重建仍可能造成数据丢失，因此不要把 Codespace 中的数据当成唯一副本。

## 3. 服务器规格与迁移准备

当前 Compose 会运行 Spring Boot app、PostgreSQL、Keycloak、Kafka 和 Redis。对于个人演示或少量并发：

- **4 核 4 GB**：可以尝试，但内存余量有限；需要监控内存、容器重启和 OOM。
- **4 核 8 GB**：更推荐，运行多个 JVM 服务时余量更充足。
- **3 Mbps**：普通页面/API 访问通常可用；大量并发或大文件传输会受带宽限制。

购买前确认是否另有限制：月流量、磁盘容量/IO、快照和备份、IPv4、流量超额计费。公网入口继续用 Cloudflare Tunnel 时，在云防火墙中只开放必要的 SSH 管理访问，**不要开放** app、Keycloak、PostgreSQL、Redis 或 Kafka 的服务端口；Tunnel connector 使用出站连接访问 origin。

服务器上线前准备：

1. 安装并验证 Docker Engine 与 Docker Compose v2。
2. 选择稳定的 Linux LTS 系统，配置时区、自动安全更新和 SSH 密钥登录。
3. 把 Compose 文件、Keycloak realm 文件和 Tunnel 脚本放在受控部署目录。
4. 在服务器安全创建 `.env`，使用独立且强随机的数据库、Keycloak 和 collector 密钥；不要从 Codespace 复制临时数据作为生产数据。
5. 确认 `pgdata` 持久卷、备份计划及恢复演练；部署前先备份，升级后检查健康状态。
6. 为 Cloudflare Tunnel 选择服务器专用 connector/token，并将 `app` 与 `auth` 两条路由切到服务器；复核公网 issuer、Keycloak SPA redirect URI 与 web origin。
7. 建议先用 4 核 8 GB。若选择 4 核 4 GB，应在正式依赖它之前压测并检查内存峰值。

完成公网 Tunnel 和 Compose 配置后，按 [cloudflare-tunnel.md](./cloudflare-tunnel.md) 检查 Keycloak 公网设置；若 SPA 回跳地址尚未登记，可运行 `./scripts/cloudflare-tunnel.sh keycloak-uris`。

## 4. 方案 D：服务器自动部署

### 4.1 自动部署流程

当前 [CD 工作流](../../.github/workflows/cd.yml) 等待 `main` 上的 CI 成功，再为该提交构建 SHA 标签镜像并更新 `latest`。旧于当前 `main` HEAD 的 CI 结果会跳过发布，避免旧构建覆盖新版本。

服务器部署使用仓库的 `docker-compose.yml`、`docker-compose.public.yml` 和标准 `compose.server.yml`，不使用临时 `compose.debug.yml`。工作流等待 Compose 服务健康，验证本机 App health，并在容器网络内校验 Keycloak discovery 的 `issuer` 与 App 的 `KEYCLOAK_ISSUER_URI` 一致；公网 health/OIDC 只记录日志。健康检查失败时，将服务器 `.env` 的镜像 tag 切到先前容器镜像的本地 `rollback` 标签并恢复服务；数据库 schema/data 不会自动回滚。

### 4.2 启用 GitHub Actions SSH 部署

工作流将当前提交的标准 Compose 文件和 `scripts/deploy-server.sh` 暂存到服务器，然后执行部署脚本。App 镜像使用不可变提交 SHA；`latest` 仅用于便于人工拉取，不作为回滚依据。

启用前完成以下一次性准备：

1. 服务器已有 `/opt/triagedeck`、有效的 `.env`、`keycloak/realm-export.json`、Docker Compose v2.24.4+，且部署用户可运行 Docker。`.env` 必须恰有一行 `TRIAGEDECK_IMAGE_TAG=...`。
2. 服务器需能拉取 GHCR 包：预先以只读 Package 凭据登录，或按仓库策略将镜像设为公开。不要把运行时 `.env` 或 GHCR 凭据放入 GitHub Actions secrets。
   手动初始化文档使用的 GHCR 代理地址与自动部署地址不同；当前 CD Compose 和部署脚本直接使用 `ghcr.io`。只有在验证代理可取到 commit-SHA 与 rollback tag、并明确批准修改镜像源后，才能让 CD 改用代理。
3. 服务器当前需有可运行的 App 容器，以便自动部署前制作回滚镜像快照。确保服务器可出站访问 GHCR。公网入口由 nginx 提供，不需要服务器出站访问自己的域名。
4. 在仓库 GitHub Actions secrets 中配置：
   - `DEPLOY_HOST`：服务器 SSH 主机名或 IP。
   - `DEPLOY_USER`：已加入 Docker 组的专用非 root 部署用户。
   - `DEPLOY_PORT`：可选，SSH 端口；未设置时使用 `22`。
   - `DEPLOY_SSH_PRIVATE_KEY`：该部署用户对应的 SSH 私钥，保留 OpenSSH 多行格式。
   - `DEPLOY_KNOWN_HOSTS`：从可信渠道验证过指纹的 SSH `known_hosts` 行；不要在 workflow 中临时运行 `ssh-keyscan` 或关闭主机校验。
5. 确认云防火墙只开放必要的 SSH 入站，部署用户使用密钥登录；不要授予部署用户额外 sudo 权限。
6. 下一次 `main` 合并且 CI 成功后，工作流会自动部署。首轮会用标准 `compose.server.yml` 替换服务器当前 Compose 配置：长运行服务设置重启策略，Keycloak 和 App 只绑定 loopback，Postgres 不发布宿主机端口；临时 `compose.debug.yml` 不会叠加。

不要在 Actions 日志打印 secrets、`.env` 或应用请求数据。部署用户有 Docker 权限，因此应把 SSH key 当作高权限凭据保管。

### 4.3 备选：服务器自托管 GitHub Runner

Runner 直接安装在服务器并执行部署任务，初期配置直观，但它持续连接 GitHub，且拿到的仓库任务会在服务器环境中执行。若选择此方式：

- 使用专用低权限账号和专用工作目录，避免以 root 运行 Runner。
- 只将它分配给受信任仓库/分支的部署 job，不运行来自 fork 的 PR 工作流。
- 限制 Runner 可访问的文件、网络和 Docker 权限，并及时更新 Runner。
- 将应用服务与 Runner 服务隔离；仍需 SHA 镜像、健康检查、备份和回滚。

因此，对单台个人服务器，优先考虑 4.2 的 SSH 部署。

### 4.4 服务器端手动更新与恢复

自动部署不可用时，可在服务器按指定镜像 SHA 手动更新。该路径也必须使用标准 Compose 文件，不能叠加调试覆盖；以下 `COMMIT_SHA_HERE` 应替换为已发布的提交 SHA：

更新前先记录当前运行的 App 镜像 SHA。然后在 `.env` 中将 `TRIAGEDECK_IMAGE_TAG` 更新为新 SHA，并在当前 shell 中设置同值：

```bash
sed -i 's/^TRIAGEDECK_IMAGE_TAG=.*/TRIAGEDECK_IMAGE_TAG=COMMIT_SHA_HERE/' .env
export TRIAGEDECK_IMAGE_TAG=COMMIT_SHA_HERE
docker pull "ghcr.io/kuiwa/triagedeck:${TRIAGEDECK_IMAGE_TAG}"
docker compose \
  -f docker-compose.yml \
  -f docker-compose.public.yml \
  -f compose.server.yml \
  --profile kafka \
  --profile redis \
  up -d --wait --wait-timeout 420 postgres keycloak kafka redis app
docker compose \
  -f docker-compose.yml \
  -f docker-compose.public.yml \
  -f compose.server.yml \
  --profile kafka \
  --profile redis \
  run --rm kafka-init
```

验证：

```bash
docker compose \
  -f docker-compose.yml \
  -f docker-compose.public.yml \
  -f compose.server.yml \
  --profile kafka \
  --profile redis \
  ps
curl -fsS http://localhost:8080/actuator/health
curl -fsS https://app.kevivian.com/actuator/health
curl -fsS https://app.kevivian.com/realms/triagedeck/.well-known/openid-configuration
```

健康检查失败时将 `.env` 的 tag 改回记录的 SHA，再用相同 Compose 文件组合执行 `up -d --wait --wait-timeout 420 ... app`。不要用 `latest` 作为回滚依据；数据库迁移不会由此自动回滚。

## 5. 常用排障速查

| 现象 | 优先检查 |
|---|---|
| 本地 app health 返回 503 | `docker compose ps`；检查 Redis 是否用 `--profile redis` 启动；看 app 日志 |
| 公网返回 530 | Cloudflare Tunnel connector 是否在线、Public Hostname 服务端口是否正确、origin 是否可从 connector 到达 |
| Keycloak discovery 可用但登录后循环跳转/401 | 公网 `issuer` 是否一致；`docker-compose.public.yml` 是否实际叠加；SPA redirect URI/web origin 是否含公网地址 |
| Keycloak `curl -I` 返回 405 | 部分 Keycloak 路径不支持 HEAD；改用 `curl -fsS <OIDC discovery URL>` 的 GET 检查 |
| 浏览器能打开旧页面但 API/health 异常 | 确认 `app.kevivian.com` 路由指向当前运行 app，而不是旧静态托管 |
| Codespace 停止后公网不可达 | Codespace 生命周期或 Tunnel connector 已停止；恢复 Codespace 后重启 Compose/Tunnel，或迁移到常驻服务器 |

