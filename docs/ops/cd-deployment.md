# CD 自动部署（当前实现与执行清单）

> 范围：**只覆盖 GitHub Actions 对服务器的自动部署**。公网访问（域名未备案被腾讯云按 SNI 拦截）与本流程无关，另行处理，见 §6。
> 本文替代 `docs/ops/github-cd-deployment-checklist.md`（旧文档已停用，仅留作历史记录）。
> 更新时间：2026-12-03。

## 0. compose 文件怎么用（手动启动看这一节）

仓库里有 4 个 compose 文件，**只有 `docker-compose.yml` 是主文件，其余 3 个都是叠加层**（必须用 `-f` 叠在它后面，不能单独用）：

| 文件 | 作用 | 用在哪 |
|---|---|---|
| `docker-compose.yml` | 基础定义：postgres / keycloak / app / kafka / redis，app 用 `build: .` 本地构建 | 本地开发、`scripts/start-stack.sh` |
| `docker-compose.public.yml` | 公网地址相关环境变量：`KC_HOSTNAME`、`KEYCLOAK_ISSUER_URI`（`auth.kevivian.com`） | 服务器（CD 使用） |
| `compose.server.yml` | 服务器生产覆盖：改用 registry 镜像、不 build、端口收敛、`restart: unless-stopped` | 服务器（CD 使用） |
| `compose.debug.yml` | **已停用**，历史调试用（keycloak 绑 `0.0.0.0:8081`） | 不要再使用 |

**服务器上手动操作（与 CD 完全一致，务必带 profiles，否则 kafka/redis 不会启动）：**

```bash
cd /opt/triagedeck
docker compose -f docker-compose.yml -f docker-compose.public.yml -f compose.server.yml \
  --profile kafka --profile redis ps
docker compose -f docker-compose.yml -f docker-compose.public.yml -f compose.server.yml \
  --profile kafka --profile redis up -d
docker compose -f docker-compose.yml -f docker-compose.public.yml -f compose.server.yml \
  --profile kafka --profile redis logs -f app
```

> 不要在 `/opt/triagedeck` 下直接敲 `docker compose up -d`：那只会读 `docker-compose.yml`，会用 `build: .` 尝试构建镜像、并把 postgres/kafka 端口发布到公网。

**本地开发（Mac）**：`docker compose up -d` 即可，不要叠加任何服务器文件。

## 1. 部署链路

```text
push / merge to main
  → CI(test) success
  → CD(workflow_run)
      → publish：构建镜像并推送 ghcr.io/kuiwa/triagedeck:<commit-sha> 与 :latest
      → deploy ：Actions runner 通过 SSH（BatchMode + 固定 host key）
                 上传 docker-compose.yml、docker-compose.public.yml、
                      compose.server.yml、scripts/deploy-server.sh 到 /tmp/triagedeck-deploy-<sha>
                 执行 deploy-server.sh <sha> <stage_dir>
```

`deploy-server.sh` 的动作顺序：

1. 校验 tag 是 40 位 SHA、stage 目录合法、非 root 执行；
2. **部署前快照**：备份三份 Compose 文件到 `/opt/triagedeck/.deploy-backup/`，记录当前 app 容器实际使用的 Compose 文件列表，并把当前镜像打成 `:rollback`；
3. 把三份 Compose 文件安装到 `/opt/triagedeck`；
4. 校验 `.env`、`keycloak/realm-export.json` 存在，且 `TRIAGEDECK_IMAGE_TAG` 恰好一行；
5. 用 `docker compose config --quiet` 校验配置；
6. 把 `.env` 的 tag 改为本次 SHA；
7. 镜像就绪：本地已有 `<repository>:<sha>` 则跳过拉取；否则经 `compose.server.yml` 配置的镜像仓库拉取（单次 `timeout 900`，最多 3 次）。仓库不是 `ghcr.io` 时，先用 `ghcr.io` 的 manifest digest 校验镜像代理返回的是同一镜像；
8. `compose up -d --wait`（postgres/keycloak/kafka/redis/app）→ `compose run --rm kafka-init`；
9. **健康判据（方案甲）**：
   - 硬判据：`http://127.0.0.1:8080/actuator/health` 返回 `UP`；
   - 硬判据：容器网络内读取 Keycloak discovery，`issuer` 必须等于 app 的 `KEYCLOAK_ISSUER_URI`（由 `docker compose config --format json` 读取）；
   - 公网 `https://app.kevivian.com/actuator/health` 与 `https://auth.kevivian.com/...` **只打印日志**，失败不阻断、不触发回滚；
10. 任一步失败 → **完整回滚**：还原部署前的三份 Compose 文件、按部署前实际使用的文件集合（含临时 override）重建容器，并用 `:rollback` 固定部署前镜像；随后重新计算该配置的 issuer 期望值，`compose up -d --wait` 并校验本地健康与容器内 issuer。**数据库与 Flyway schema 不会回滚。**

## 2. 当前状态（逐项）

| ID | 项目 | 状态 | 说明 |
|---|---|---|---|
| CD-1 | 工作流 `.github/workflows/cd.yml` | 已完成 | `main` 的 CI 成功后触发；`publish` + `deploy`；跳过旧于 main HEAD 的 CI 结果。PR #9 head `942e421`，`test` 成功 |
| CD-2 | 部署脚本 `scripts/deploy-server.sh` | 已完成 | 部署前快照 / 切换 tag / 拉取 / 等待健康 / 失败时恢复镜像与 Compose 配置 |
| CD-3 | 健康判据改为本地校验（方案甲） | 已完成 | 提交 `942e421`；公网检查降级为日志 |
| CD-4 | 服务器前置条件 | 已完成 | `deploy` 有 Docker 权限；`/opt/triagedeck` 可写；`.env` 有 1 条 tag；标准 Compose 校验通过 |
| CD-5 | 服务器镜像源 | 已完成（改用代理） | 直连 GHCR 时 blob 走 `pkg-containers.githubusercontent.com`（185.199.10x/11x.154）反复 reset、实测 22KB/s；改经 `ghcr.dockerproxy.net`，实测 28s 拉完同一镜像，manifest digest 与 `ghcr.io` 一致。见 §2.2 |
| CD-6 | GitHub Actions Secrets 名称 | 已完成 | 2026-12-03 用户确认 5 个名称均已添加（含 `DEPLOY_PORT=22`） |
| CD-7 | 合并 PR | 已完成 | PR #9（本地判据）、#10（完整回滚）、#11（镜像代理）、#12（`timeout` 调用修复）均已合入 `main` |
| CD-8 | 自动部署验证 | 已完成 | run 47103323616（merge `d91e250`）：publish + deploy 全绿，镜像经代理 40s 拉完，容器 healthy，见 §2.3 |
| CD-9 | 回滚验证 | 已完成 | run 47074337756 拉取失败后自动回滚，镜像/端口/issuer/访问均恢复 |
| CD-10 | 公网入口 | 非阻塞 | 腾讯云未备案 SNI 拦截，另行处理，见 §6 |
| CD-11 | Actions 访问服务器 22 端口 | 已完成 | 2026-12-03 `ufw limit 22/tcp`，境外多点实测可达 |
| CD-12 | app 端口绑定 | 已完成（按你的选择保留外部访问） | `compose.server.yml` 改为 `${TRIAGEDECK_APP_HOST_BIND:-127.0.0.1}:8080:8080`，服务器 `.env` 设 `TRIAGEDECK_APP_HOST_BIND=0.0.0.0`，部署成功后仍可用 `http://1.15.146.245:8080` 访问。**公网入口落地后删掉 `.env` 这一行即回到 loopback（明文暴露只是临时手段）** |

### 2.1 最近一次部署尝试（2026-12-03 17:16–17:31）

- Actions run：<https://github.com/kuiwa/TriageDeck/actions/runs/47074337756>
- `publish` 成功；`deploy` 在 `compose pull app` 阶段失败：
  `failed to copy: read tcp ...->185.199.111.154:443: read: connection reset by peer`
- 回滚成功：日志 `Previous image and Compose configuration restored; health checks passed.`
- 回滚后状态：
  - `.env`：`TRIAGEDECK_IMAGE_TAG=rollback`
  - app/keycloak：`0.0.0.0:8080` / `0.0.0.0:8081`（恢复到部署前）
  - issuer：`https://app.kevivian.com/realms/triagedeck`
  - `http://1.15.146.245:8080/actuator/health` → `200`
- 服务器保留 `/opt/triagedeck/compose.current.yml`（当前运行配置的 override，固定 `image: ghcr.io/kuiwa/triagedeck:rollback`）；下一次部署会把它记录进回滚快照。

### 2.2 镜像拉取失败的原因与处置（2026-12-03 19:30 复测）

失败不是超时，也不是镜像太大：

- deploy job 09:17:34 → 09:31:02（13m28s），其中 `Stage standard Compose files` 占 13m24s——该 step 实际执行整个 `deploy-server.sh`，时间全花在 `compose pull app`；
- 日志里 `1f3a340a25b4 Downloading 1.049MB` 重复约 6900 行且数值不变，说明连接没有数据进来；该 layer 实际 84.5MB；
- 其余 7 个 layer 都是 `Already exists`（本地已有），只有这 1 层要下载；
- 最后报 `failed to copy: read tcp 10.0.0.14:...->185.199.111.154:443: read: connection reset by peer`。

19:30 在服务器复测：`https://ghcr.io/v2/` 0.8s 返回 401（正常），但 blob 域 `pkg-containers.githubusercontent.com` 强制解析到 `185.199.111.154` 时 15s 收不到任何字节；强制到 `185.199.108.154` 才 2s 返回。本机直连同一 blob 仅 22KB/s。即：GitHub 的容器 CDN 边缘节点在这条链路上随机挂死/RST，与镜像体积、Actions 超时无关。

处置：

- `compose.server.yml` 的镜像仓库改为 `${TRIAGEDECK_IMAGE_REPOSITORY:-ghcr.dockerproxy.net/kuiwa/triagedeck}`，仍可用 `.env` 的 `TRIAGEDECK_IMAGE_REPOSITORY` 覆盖；
- `deploy-server.sh` 拉取前用 `ghcr.io` 的 manifest digest 校验代理返回同一镜像（代理是第三方，必须对齐可信源）；
- 本地已有该 tag 时跳过拉取，拉取失败按 15 分钟超时重试 3 次。

### 2.3 首次自动部署成功（2026-12-03 20:11–20:16）

- Actions run：<https://github.com/kuiwa/TriageDeck/actions/runs/47103323616>（merge `d91e250`），`publish` 与 `deploy` 均成功；
- 关键日志：
  - `Registry mirror ghcr.dockerproxy.net serves the published manifest sha256:4d52f1d7...`（digest 与 `ghcr.io` 一致）
  - `Image ghcr.dockerproxy.net/kuiwa/triagedeck:d91e250e... Pulled`（约 40s，此前直连 GHCR 13 分钟 0 进度）
  - `Deployed image ghcr.dockerproxy.net/kuiwa/triagedeck:d91e250e...; local health and in-cluster OIDC issuer checks passed.`
- 部署后实测：
  - `.env`：`TRIAGEDECK_IMAGE_TAG=d91e250ebda2e01f2911d5ac0c75839d040ced62`
  - app 容器：`image=ghcr.dockerproxy.net/kuiwa/triagedeck:d91e250e... status=running health=healthy`
  - 端口：app `0.0.0.0:8080`（按你的选择保留外部访问）、keycloak `127.0.0.1:8081`
  - `http://127.0.0.1:8080/actuator/health` → `200`；`http://1.15.146.245:8080/actuator/health` → `200`
  - Keycloak issuer：`https://auth.kevivian.com/realms/triagedeck`，与 app 的 `KEYCLOAK_ISSUER_URI` 一致
- 遗留告警：`[public] WARN: https://auth.kevivian.com OIDC discovery is unreachable from this host.`——公网入口问题（§6），不影响 CD。

## 3. 必须由你做的事

### 3.1 Actions Secrets（已完成，2026-12-03）

GitHub 仓库 → **Settings → Secrets and variables → Actions → Repository secrets**，确认以下名称存在：

- `DEPLOY_HOST`
- `DEPLOY_USER`
- `DEPLOY_SSH_PRIVATE_KEY`
- `DEPLOY_KNOWN_HOSTS`

`DEPLOY_PORT` 建议显式写 `22`（工作流允许缺省，显式设置更清晰）。**不要把任何值发到聊天或提交到仓库。**

各 Secret 的取值来源：

| Secret | 值 | 来源 |
|---|---|---|
| `DEPLOY_HOST` | 服务器公网 IP `1.15.146.245`（或可 SSH 的域名） | 不带 `user@`、不带端口、不带路径 |
| `DEPLOY_USER` | `deploy` | 已建好的非 root 部署账号 |
| `DEPLOY_PORT` | `22` | 与服务器 SSH 端口一致；工作流会校验为合法端口 |
| `DEPLOY_SSH_PRIVATE_KEY` | 专用私钥全文（含 `BEGIN/END` 行） | 按下述步骤生成 `~/.ssh/triagedeck_actions`，私钥只进 Secret |
| `DEPLOY_KNOWN_HOSTS` | `known_hosts` 的一行（`1.15.146.245 ssh-ed25519 AAAA...`） | `ssh-keyscan` 取得并与服务器指纹核对 |

生成专用部署密钥（在 Mac 上；已存在则跳过）：

```bash
test -e ~/.ssh/triagedeck_actions || \
  ssh-keygen -t ed25519 -C "github-actions-triagedeck" -f ~/.ssh/triagedeck_actions -N ""
cat ~/.ssh/triagedeck_actions.pub
```

把公钥装到服务器的 `deploy` 账号（用现有管理员账号 `ubuntu`）：

```bash
scp -i ~/.ssh/id_ed25519 ~/.ssh/triagedeck_actions.pub ubuntu@1.15.146.245:/tmp/td_actions.pub
ssh -i ~/.ssh/id_ed25519 ubuntu@1.15.146.245 \
  'sudo install -d -m 700 -o deploy -g deploy /home/deploy/.ssh && \
   sudo sh -c "cat /tmp/td_actions.pub >> /home/deploy/.ssh/authorized_keys" && \
   sudo chown deploy:deploy /home/deploy/.ssh/authorized_keys && \
   sudo chmod 600 /home/deploy/.ssh/authorized_keys && rm -f /tmp/td_actions.pub'
```

取得并核对 host key：

```bash
# 服务器上（管理员）
sudo ssh-keygen -lf /etc/ssh/ssh_host_ed25519_key.pub

# Mac 上
ssh-keyscan -p 22 -t ed25519 1.15.146.245 > ~/.ssh/triagedeck_known_hosts
awk '{print $2, $3}' ~/.ssh/triagedeck_known_hosts > /tmp/td_host.pub
ssh-keygen -lf /tmp/td_host.pub
```

两处指纹必须逐字一致。然后验证非交互登录：

```bash
ssh -i ~/.ssh/triagedeck_actions -p 22 -o BatchMode=yes \
  -o StrictHostKeyChecking=yes -o "UserKnownHostsFile=$HOME/.ssh/triagedeck_known_hosts" \
  deploy@1.15.146.245 'id -un && docker info >/dev/null && echo OK'
```

预期输出 `deploy` 与 `OK`。写入 GitHub 时建议用剪贴板，避免换行被破坏：

```bash
pbcopy < ~/.ssh/triagedeck_actions      # 粘贴到 DEPLOY_SSH_PRIVATE_KEY
pbcopy < ~/.ssh/triagedeck_known_hosts  # 粘贴到 DEPLOY_KNOWN_HOSTS
```

注意：私钥、数据库口令、`.env` 内容都不要提交到仓库或贴到聊天。

### 3.2 合并与首轮部署（已完成，2026-12-03）

合并 <https://github.com/kuiwa/TriageDeck/pull/11> 即触发一次真实部署，影响如下：

- `publish`：构建并推送本次合并 SHA 的镜像到 GHCR；
- `deploy`：服务器镜像改从 `ghcr.dockerproxy.net/kuiwa/triagedeck:<sha>` 取（manifest digest 与 `ghcr.io` 比对通过才继续）；
- 服务器切换到标准 Compose：keycloak 只监听 loopback，postgres/kafka/redis 不再发布宿主端口；
- app 仍可用 `http://1.15.146.245:8080` 访问（`.env` 中 `TRIAGEDECK_APP_HOST_BIND=0.0.0.0`，你已确认保留）；
- app 重启，预计中断 1–2 分钟；
- OIDC issuer 从 `https://app.kevivian.com/realms/triagedeck` 切到 `https://auth.kevivian.com/realms/triagedeck`。

失败时脚本自动回滚 app 镜像（数据库不回滚）。

**CD-11 已解决（历史记录）**：`ufw` 原本只允许 `117.176.187.85` 访问 22，Actions runner 连不进来；2026-12-03 已执行 `sudo ufw limit 22/tcp`（`sshd` 仅公钥），并用境外节点验证 22 可达。若将来再次出现 SSH 超时，先查 `sudo ufw status numbered`，再查腾讯云安全组的 `TCP:22` 入站规则。

**结果**：PR #11、#12 已合入 `main`，CD 于 run 47103323616 首次自动部署成功（见 §2.3）。后续只需正常合入 PR，CD 会自动部署。

### 3.3 （可选，不阻塞 CD）备份加密并上传异地

`~/triagedeck-backups/` 下已由助手复制两份 `.sql` 并核对哈希。加密：

```bash
set -euo pipefail
for f in "$HOME/triagedeck-backups/"*.sql; do
  openssl enc -aes-256-cbc -pbkdf2 -iter 200000 -salt -in "$f" -out "$f.enc"
  openssl enc -d -aes-256-cbc -pbkdf2 -iter 200000 -in "$f.enc" | cmp - "$f"
done
chmod 600 "$HOME/triagedeck-backups/"*.sql.enc
```

然后把 `.sql.enc` 上传到你批准的异地存储，口令放密码管理器。

## 4. 首轮部署后验收（助手执行）

在服务器检查：

```bash
cd /opt/triagedeck
grep '^TRIAGEDECK_IMAGE_TAG=' .env
docker compose -f docker-compose.yml -f docker-compose.public.yml -f compose.server.yml \
  --profile kafka --profile redis ps
curl -fsS http://127.0.0.1:8080/actuator/health
docker compose -f docker-compose.yml -f docker-compose.public.yml -f compose.server.yml \
  --profile kafka --profile redis port keycloak 8080
```

验收标准：

- `.env` 的 tag 等于本次合并的 commit SHA；
- `app` 本机 health 为 `UP`；
- `app`/`keycloak` 只监听 `127.0.0.1`；`postgres`/`kafka`/`redis` 无宿主端口；
- `kafka-init` 成功退出（一次性任务）；
- Actions 的 `publish` 与 `deploy` job 均为 success。

公网 health / OIDC 结果记入日志即可，不作为失败依据。

## 5. 失败处理

| 现象 | 处理 |
|---|---|
| `publish` 失败 | 看 build/push 日志；核对 CI 结论、`packages: write`、GHCR 包权限 |
| SSH 失败 | 核对 `DEPLOY_HOST/USER/PORT`、私钥与 `DEPLOY_KNOWN_HOSTS`、防火墙 |
| 脚本报找不到 app 容器 | 确认 `/opt/triagedeck`、Compose project 与服务名；先恢复 app 再重试 |
| 本机 health 失败 | 看 `app/postgres/keycloak/kafka/redis` 日志；确认自动回滚结果 |
| OIDC issuer 不一致 | 检查 `.env`/`docker-compose.public.yml` 的 `KC_HOSTNAME` 与 `KEYCLOAK_ISSUER_URI` 是否同源 |
| 回滚后仍不健康 | 不要反复重跑；保留现场、按备份恢复流程处理 |

手动回滚（脚本已自动执行，仅在需要时使用）：

```bash
cd /opt/triagedeck
sed -i 's/^TRIAGEDECK_IMAGE_TAG=.*/TRIAGEDECK_IMAGE_TAG=rollback/' .env
docker compose -f docker-compose.yml -f docker-compose.public.yml -f compose.server.yml \
  --profile kafka --profile redis up -d --wait --wait-timeout 420 postgres keycloak kafka redis app
```

## 6. 非阻塞事项：公网入口

- 服务器是腾讯云大陆节点，域名未备案；腾讯云按 **SNI** 拦截：TLS 到 IP 返回 200，SNI 换成 `app.kevivian.com` 即 `Connection reset`；境外 HTTP 返回 302 到 `dnspod.qcloud.com/static/webblock.html`。
- 影响：浏览器无法用域名走 HTTPS；当前只有 `http://<服务器IP>:8080` 可用。Let's Encrypt HTTP-01 也无法通过。
- 候选方案（另排期）：8443 非标端口（需腾讯云安全组放行）/ ICP 备案 / 香港或境外反代 / 暂不处理。
- Cloudflare Tunnel 曾启用验证可用，已按用户要求（延迟）停用，不属于 CD 依赖项。

## 7. 变更记录

| 日期 | 变更 |
|---|---|
| 2026-12-03 | 新建本文；健康判据改为本地校验（方案甲）：公网 health/OIDC 只记日志，不再触发回滚 |
| 2026-12-03 | 修复回滚：部署前备份 Compose 文件并记录运行时文件集合；失败时同时恢复镜像、文件与端口绑定，而非只改 `.env` tag |
