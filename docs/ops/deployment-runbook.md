# TriageDeck 部署操作手册

> 目标：先在 GitHub Codespace 用 GHCR 镜像运行 TriageDeck（方案 B），之后迁移到自有服务器并自动部署（方案 D）。
> 当前仓库的 CD 只构建并推送 `ghcr.io/kuiwa/triagedeck:latest`，**尚未实现服务器自动部署**。
> Cloudflare Tunnel 的域名、路由与应用公网配置详见 [cloudflare-tunnel.md](./cloudflare-tunnel.md)。
> Ubuntu 24.04 LTS 服务器从零搭建步骤详见 [ubuntu-24.04-server-setup.md](./ubuntu-24.04-server-setup.md)。

## 1. 部署路线

| 阶段 | 方案 | 用途 |
|---|---|---|
| 现在 | B：Codespace 拉取 GHCR 镜像并用 Compose 启动依赖 | 验证发布镜像、公网访问和登录流程 |
| 后续 | D：自有服务器运行 Compose，GitHub Actions 通过 SSH 部署 | Codespace 回收后仍可持续在线 |

建议服务器阶段采用 **SSH 部署**：GitHub-hosted Actions 通过受限 SSH 凭据触发服务器更新，不必让服务器长期持有 GitHub Runner。自托管 Runner 可作为备选，见 §5.3。

## 2. 方案 B：在 Codespace 使用 GHCR 镜像

### 2.1 前置条件

- Codespace 已打开本仓库，Docker daemon 和 Compose v2 可用。
- 根目录 `.env` 已配置真实口令。新环境可从模板开始：

  ```bash
  cd /workspaces/TriageDeck
  cp .env.example .env
  ```

  用编辑器填写 `POSTGRES_PASSWORD`、`KEYCLOAK_ADMIN_PASSWORD`、三个 `KC_DEMO_*_PASSWORD` 和 `KC_COLLECTOR_SECRET`。不要提交 `.env`，也不要把密钥贴进命令或聊天。
- `KEYCLOAK_HOST_PORT` 必须与实际可用端口一致。本 Codespace 使用 `8082`；如果端口不同，需同步检查公网 Tunnel origin。
- Cloudflare Zero Trust 中已有 `app.kevivian.com` 和 `auth.kevivian.com` 两条 Public Hostname 路由，分别转到 app 的 `8080` 和 Keycloak 的 Codespace 主机端口。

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
- Keycloak discovery JSON 中 `issuer` 为 `https://auth.kevivian.com/realms/triagedeck`。

如果 app 不是 healthy，先看日志和各容器状态：

```bash
"${COMPOSE[@]}" ps
"${COMPOSE[@]}" logs --tail=150 app
"${COMPOSE[@]}" logs --tail=100 redis
```

公网烟测：

```bash
curl -fsS https://app.kevivian.com/actuator/health
curl -fsS https://auth.kevivian.com/realms/triagedeck/.well-known/openid-configuration
```

浏览器打开 `https://app.kevivian.com`，实际验证登录、页面刷新和退出。Keycloak 根路径返回 HTTP 302 可以是正常重定向；用 OIDC discovery URL 判断 realm 是否可用。

### 2.5 启动 Cloudflare Tunnel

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

### 4.1 当前能力和缺口

当前 [CD 工作流](../../.github/workflows/cd.yml) 在 push 到 `main` 后构建并推送 `ghcr.io/<owner>/triagedeck:latest`。它没有 SSH 到服务器、更新 Compose、部署后健康检查或失败回滚步骤。

镜像标签目前只有可变的 `latest`。服务器自动部署前建议补齐：

- 用提交 SHA 或 release 版本生成不可变镜像标签，同时按需保留 `latest`。
- 让部署依赖 CI 成功；不要让发布和测试彼此无关地并发执行。
- 部署后检查 app health、Keycloak OIDC discovery 和公网路径。
- 健康检查失败时停止推进并保留上一个可回滚镜像版本。
- GitHub secrets 仅保存 SSH 私钥等部署凭据，不保存应用运行时 `.env`。

在这些功能加入并验证前，可按 §4.4 手动在服务器拉取和更新。

### 4.2 推荐：GitHub Actions 通过 SSH 部署

流程：CI 成功 → 构建并推送带 SHA 的 GHCR 镜像 → Actions 通过 SSH 触发服务器部署脚本 → 服务器拉取该 SHA 镜像 → 更新 app → 健康检查，失败则恢复旧版本。

人工实施清单：

1. 在服务器建立非 root 部署用户；只允许该用户通过 SSH key 登录。仅授予运行部署所需的权限。
2. 在服务器部署目录准备 Compose 配置、GHCR 镜像 override 和部署脚本。应用运行密钥只放服务器 `.env`，权限限制为部署用户/服务用户可读。
3. 服务器用只读 Package 权限认证 GHCR；若镜像设为公开，可按组织策略省略登录。
4. 给部署脚本传入明确的镜像 SHA，而不是只拉 `latest`。脚本执行 pull、更新 app、等待健康检查；失败时恢复之前的镜像 tag。
5. 在 GitHub Actions 配置服务器地址、部署用户名和 SSH 私钥 secrets；为 SSH 主机密钥配置固定的 `known_hosts`，不要关闭主机校验。
6. 在 workflow 中将部署 job 设为测试通过后的下游任务，并限制只部署受信任的 `main`/release。
7. 首次部署先手动执行并记录成功的镜像 SHA；之后再启用 Actions 自动触发。

不要在 Actions 日志打印 secrets、`.env` 或应用请求数据。

### 4.3 备选：服务器自托管 GitHub Runner

Runner 直接安装在服务器并执行部署任务，初期配置直观，但它持续连接 GitHub，且拿到的仓库任务会在服务器环境中执行。若选择此方式：

- 使用专用低权限账号和专用工作目录，避免以 root 运行 Runner。
- 只将它分配给受信任仓库/分支的部署 job，不运行来自 fork 的 PR 工作流。
- 限制 Runner 可访问的文件、网络和 Docker 权限，并及时更新 Runner。
- 将应用服务与 Runner 服务隔离；仍需 SHA 镜像、健康检查、备份和回滚。

因此，对单台个人服务器，优先考虑 4.2 的 SSH 部署。

### 4.4 服务器端手动更新（自动化前的过渡步骤）

服务器已准备好 Compose、`.env`、公网 overlay、GHCR 访问权限后，按指定镜像版本部署。以下 `COMMIT_SHA_HERE` 应替换为 workflow 生成的提交 SHA 或 release tag：

```bash
docker pull ghcr.io/kuiwa/triagedeck:COMMIT_SHA_HERE
```

Compose 中 app 服务需使用该镜像，而非 `build: .`。在应用镜像 override 就绪后，启动或更新：

```bash
cat >compose.image.yml <<'EOF'
services:
  app:
    image: ghcr.io/kuiwa/triagedeck:${TRIAGEDECK_IMAGE_TAG:?set TRIAGEDECK_IMAGE_TAG}
    build: !reset null
EOF

export TRIAGEDECK_IMAGE_TAG=COMMIT_SHA_HERE
docker pull "ghcr.io/kuiwa/triagedeck:${TRIAGEDECK_IMAGE_TAG}"
docker compose \
  -f docker-compose.yml \
  -f docker-compose.public.yml \
  -f compose.image.yml \
  --profile kafka \
  --profile redis \
  up -d --no-build
```

验证：

```bash
docker compose ps
curl -fsS http://localhost:8080/actuator/health
curl -fsS https://app.kevivian.com/actuator/health
curl -fsS https://auth.kevivian.com/realms/triagedeck/.well-known/openid-configuration
```

每次更新前记录当前 app 镜像 tag；升级失败时将 override 中的 app 镜像改回该 tag，再执行同一条 `up -d --no-build` 命令。不要用 `latest` 作为唯一回滚依据。

## 5. 常用排障速查

| 现象 | 优先检查 |
|---|---|
| 本地 app health 返回 503 | `docker compose ps`；检查 Redis 是否用 `--profile redis` 启动；看 app 日志 |
| 公网返回 530 | Cloudflare Tunnel connector 是否在线、Public Hostname 服务端口是否正确、origin 是否可从 connector 到达 |
| Keycloak discovery 可用但登录后循环跳转/401 | 公网 `issuer` 是否一致；`docker-compose.public.yml` 是否实际叠加；SPA redirect URI/web origin 是否含公网地址 |
| Keycloak `curl -I` 返回 405 | 部分 Keycloak 路径不支持 HEAD；改用 `curl -fsS <OIDC discovery URL>` 的 GET 检查 |
| 浏览器能打开旧页面但 API/health 异常 | 确认 `app.kevivian.com` 路由指向当前运行 app，而不是旧静态托管 |
| Codespace 停止后公网不可达 | Codespace 生命周期或 Tunnel connector 已停止；恢复 Codespace 后重启 Compose/Tunnel，或迁移到常驻服务器 |

