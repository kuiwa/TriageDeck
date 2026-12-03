# GitHub CD 服务器部署执行清单

> 用途：按顺序启用并验证 `main` 合并后的 GitHub Actions 自动部署。每项完成后更新状态和证据；遇到问题时登记在本文末尾的问题记录表，解决后补上原因、处理方式和验证结果。
>
> 此清单不替代 [deployment-runbook.md](./deployment-runbook.md) 或 [ubuntu-24.04-server-setup.md](./ubuntu-24.04-server-setup.md)。所有密码、PAT、SSH 私钥、Cloudflare Token 和 `.env` 内容都不得写入本文、GitHub issue、日志或聊天。

## 1. 状态约定与当前快照

状态只使用以下值：

| 状态 | 含义 |
|---|---|
| 未开始 | 尚未执行 |
| 进行中 | 正在处理，尚未通过验收 |
| 已完成 | 验收通过，并在“证据/备注”中记录结果 |
| 未验证 | 配置或外部状态无法从当前权限确认 |
| 阻塞 | 暂时不能继续；必须在问题记录表登记阻塞原因 |
| 已解决 | 仅用于问题表，且必须已复测通过 |

| 项目 | 当前记录 |
|---|---|
| CD 实现 | PR #9 已打开；远端分支当前包含 `cf865fb`。本地后续文档修正提交 `d480165` 尚未推送 |
| 工作流触发 | `main` 上的 CI 成功后触发 CD；PR 本身不部署 |
| 部署方式 | GitHub-hosted Actions 经 SSH 部署，固定校验 SSH host key |
| 部署镜像 | 提交 SHA 标签；`latest` 仅作便利标签，不能作为回滚依据 |
| 服务器配置切换 | 首次成功部署会从临时 `compose.debug.yml` 切到标准 Compose 文件组合 |
| 最近验证时间 | 2026-12-03；工作区 SSH 可登录 `deploy`。App 本机及公网 health 为 `UP`，但部署前置条件和 OIDC 检查仍有阻塞 |
| GitHub Actions Secrets | Secret 值不可由工作流/API读取；配置状态仍需仓库管理员确认 |

服务器文档记录的当前状态是临时调试 Compose 覆盖。执行前请重新确认实际状态；在首轮部署成功前，按调试 Compose 文件组合操作，切勿只用基础 Compose 文件启动服务。

## 2. 执行总览

| ID | 项目 | 状态 | 证据/备注 |
|---|---|---|---|
| CD-01 | 将部署实现推送到 GitHub 并创建 PR | 进行中 | PR #9 已开；PR head 为 `cf865fb`，`test` 检查成功。本地 `d480165` 还未推送 |
| CD-02 | 检查服务器前置条件与当前运行状态 | 阻塞 | App 本机/公网 health 为 `UP`，但仍是调试 Compose；`deploy` 无 Docker socket 权限、部署目录不可写、`.env` 缺少镜像 tag；见 CD-I01～CD-I03、CD-I07 |
| CD-03 | 完成 PostgreSQL 与 Keycloak 数据库备份 | 阻塞 | 尚未备份；需先恢复部署用户 Docker 权限 |
| CD-04 | 确认部署用户可以从 `ghcr.io` 拉取镜像 | 阻塞 | 用 `ubuntu` 用户直接拉取时 GHCR blob 请求超时；未得到完整拉取结果，见 CD-I04 |
| CD-05 | 配置部署 SSH 公钥并验证 SSH 主机指纹 | 进行中 | 本工作区已通过 SSH 以 `deploy` 登录成功；尚未确认 GitHub Actions 使用的私钥/host key secrets |
| CD-06 | 在 GitHub 仓库配置 Actions Secrets | 未验证 | Secret 值不可读取，需仓库管理员确认配置情况 |
| CD-07 | CI 通过后合并 PR 到 `main` | 未开始 | PR #9 仍打开、未合并；其 `test` check 对 `cf865fb` 成功 |
| CD-08 | 检查 CD、服务器健康状态和标准 Compose 切换结果 | 阻塞 | 尚未部署；标准 Compose 校验因缺少 `TRIAGEDECK_IMAGE_TAG` 失败；公网 OIDC TLS 校验失败，见 CD-I03、CD-I05 |
| CD-09 | 如有失败，登记问题并验证修复 | 进行中 | 已登记 CD-I01～CD-I07 |

完成一项后，将该项状态改为 `已完成`，并记录时间、Actions run 链接、commit SHA 或服务器检查结果。不要把秘密值记入证据栏。

## 3. CD-01：推送实现并创建 PR

实现提交为 `cf865fb`，后续 SSH host key 文档修正为 `d480165`。目前 PR #9 的远端 head 仍是 `cf865fb`，推送前先确认本地工作区：

```bash
cd /Users/wangkui/repository/TriageDeck
git status --short --branch
git log -1 --oneline
git push -u origin cd-deployment
```

在 GitHub 创建 `cd-deployment` → `main` 的 PR。PR 阶段应运行 CI；此时 CD 不应部署。**不要在服务器准备及 GitHub Secrets 配置完成前合并 PR。**

验收：

- PR 包含 CD 工作流、部署脚本和部署文档。
- PR CI 成功。
- 没有把 `.env`、密钥或部署备份加入提交。

## 4. CD-02：检查服务器前置条件

使用现有管理员方式登录服务器，再以部署用户检查。将主机、用户、SSH 端口替换为实际值：

```bash
ssh -p 22 deploy@SERVER_HOST
cd /opt/triagedeck
id -un
docker compose version
docker info >/dev/null
test -f /opt/triagedeck/.env
test -f /opt/triagedeck/keycloak/realm-export.json
grep -c '^TRIAGEDECK_IMAGE_TAG=' /opt/triagedeck/.env
docker compose -f docker-compose.yml -f compose.debug.yml \
  --profile kafka --profile redis ps
curl -fsS http://127.0.0.1:8080/actuator/health
```

预期：

- 部署用户是非 root 用户，且不使用 `sudo` 运行部署流程。
- `docker compose version` 显示 v2.24.4 或以上，`docker info` 成功。
- `.env` 和 `keycloak/realm-export.json` 存在；`.env` 中 `TRIAGEDECK_IMAGE_TAG` 恰好一行。
- 当前 Compose 能看到正在运行的 App 容器。部署脚本依赖这个容器制作回滚镜像快照；如果查不到 App，先停止，不要合并。
- 本机 App health 返回 JSON，状态为 `UP`。

同时确认服务器可以出站访问 GHCR 和公网 health/OIDC 地址；Cloudflare Tunnel 当前可用，路由指向服务器本机 App/Keycloak 端口。Tunnel 服务可由管理员检查：

```bash
sudo systemctl is-active cloudflared-triagedeck.service
```

如果 Tunnel 名称不是 `triagedeck`，请检查实际对应的 systemd unit。

不要 `cat .env`、运行会打印全部环境变量的命令，或把 `.env` 内容贴到日志/聊天。

## 5. CD-03：备份数据库

首轮部署前备份业务库 `triagedeck` 和 Keycloak 库 `keycloak`。以下命令使用服务器当前的调试 Compose 组合：

```bash
cd /opt/triagedeck
BACKUP_DIR="$HOME/triagedeck-backups"
mkdir -m 700 -p "$BACKUP_DIR"
BACKUP_TS=$(date -u +%Y%m%dT%H%M%SZ)

docker compose -f docker-compose.yml -f compose.debug.yml \
  --profile kafka --profile redis exec -T postgres \
  pg_dump -U triagedeck triagedeck \
  >"$BACKUP_DIR/triagedeck-$BACKUP_TS.sql"

docker compose -f docker-compose.yml -f compose.debug.yml \
  --profile kafka --profile redis exec -T postgres \
  pg_dump -U triagedeck keycloak \
  >"$BACKUP_DIR/keycloak-$BACKUP_TS.sql"

chmod 600 "$BACKUP_DIR"/*.sql
test -s "$BACKUP_DIR/triagedeck-$BACKUP_TS.sql"
test -s "$BACKUP_DIR/keycloak-$BACKUP_TS.sql"
```

将备份加密并复制到服务器以外的安全位置，记录备份位置和时间，但不要把数据库备份提交到 Git。CD 的自动回滚只恢复 App 镜像，不会回滚 Flyway schema 或数据库数据。

## 6. CD-04：验证 GHCR 拉取权限

在服务器上以**部署用户**测试工作流实际使用的 GHCR 地址：

```bash
docker pull ghcr.io/kuiwa/triagedeck:latest
```

若镜像为私有且拉取提示未授权，用只具备 `read:packages` 权限的凭据登录。凭据在交互提示中输入，不要放进命令参数：

```bash
docker login ghcr.io -u GITHUB_USERNAME
```

成功标准：部署用户可以拉取 `ghcr.io/kuiwa/triagedeck`。只测试 `ghcr.docker.proxy.net` 不够；当前部署脚本使用 `ghcr.io`。若只有代理地址可用，将此项标为 `阻塞` 并记录问题，先解决地址/网络配置，不要继续合并。

## 7. CD-05：准备 SSH 部署密钥和 host key

在可信的管理员电脑生成专用 Ed25519 key，确保目标文件尚不存在。当前工作流直接使用 `ssh` 的 `BatchMode`，因此私钥不能要求交互式口令：

```bash
ssh-keygen -t ed25519 \
  -C "github-actions-triagedeck" \
  -f ~/.ssh/triagedeck_actions \
  -N ""
```

把 `~/.ssh/triagedeck_actions.pub` 公钥添加到服务器部署用户的 `~/.ssh/authorized_keys`。用现有管理员登录方式编辑时，确保 `.ssh` 目录权限为 `700`、`authorized_keys` 权限为 `600`，属主为部署用户。**只将私钥放入 GitHub Secret，不要提交或复制进项目目录。** Docker 组具有接近 root 的权限，应限制对部署账户和该 Secret 的访问。

以下步骤分开在两台机器上执行：先从服务器控制台/现有管理员会话获取服务器自身 host key 指纹，再在 Mac 管理员电脑收集待校验的 host key。`known_hosts` 是客户端保存服务器身份的文件；它与上一步供 `deploy` 登录的客户端公钥用途不同。

在服务器（VM）上查看真实 host key 指纹：

```bash
sudo ssh-keygen -lf /etc/ssh/ssh_host_ed25519_key.pub
```

在 Mac 的本地终端收集服务器提供的 host key，并将 known_hosts 格式转换为公钥格式后计算指纹：

```bash
mkdir -p "$HOME/.ssh"
chmod 700 "$HOME/.ssh"
ssh-keyscan -p 22 -t ed25519 SERVER_HOST \
  > "$HOME/.ssh/triagedeck_known_hosts"
test -s "$HOME/.ssh/triagedeck_known_hosts"
awk '{print $2, $3}' "$HOME/.ssh/triagedeck_known_hosts" \
  > /tmp/triagedeck_host_key.pub
ssh-keygen -lf /tmp/triagedeck_host_key.pub
chmod 600 "$HOME/.ssh/triagedeck_known_hosts"
```

将 Mac 上计算出的指纹与服务器上查到的指纹逐字比对。`ssh-keyscan` 本身不能证明服务器身份；指纹不一致或无法核实时，停止操作，不要信任该 host key。若服务器未启用 Ed25519 host key，改用服务器实际启用的 host key 类型。确认一致后，将 Mac 上 `~/.ssh/triagedeck_known_hosts` 的原始行用于 SSH 测试和 `DEPLOY_KNOWN_HOSTS` Secret。若 SSH 使用非默认端口，`ssh-keyscan -p PORT` 生成的主机字段应为 `[HOST]:PORT`，并且本地测试、`DEPLOY_HOST` 和 Secret 中的主机名要一致。

验证部署 key 可以非交互登录并运行 Docker：

```bash
ssh -i ~/.ssh/triagedeck_actions \
  -p 22 \
  -o BatchMode=yes \
  -o StrictHostKeyChecking=yes \
  -o "UserKnownHostsFile=$HOME/.ssh/triagedeck_known_hosts" \
  deploy@SERVER_HOST \
  'id -un && docker compose version && docker info >/dev/null'
```

## 8. CD-06：设置 GitHub Actions Secrets

GitHub 仓库页面进入 **Settings → Secrets and variables → Actions → Repository secrets**，逐项添加：

| Secret | 值 |
|---|---|
| `DEPLOY_HOST` | SSH 主机名或 IP，不带 `user@`、协议或路径 |
| `DEPLOY_USER` | 已授权的非 root 部署用户 |
| `DEPLOY_PORT` | 可选；非 22 端口才设置 |
| `DEPLOY_SSH_PRIVATE_KEY` | `triagedeck_actions` 私钥全文，包含 BEGIN/END 行 |
| `DEPLOY_KNOWN_HOSTS` | 已经核对指纹的 `known_hosts` 原始行 |

不要把服务器 `.env`、数据库密码或 GHCR PAT 添加为 Actions Secret。工作流使用 `GITHUB_TOKEN` 发布镜像；服务器拉取私有镜像所需的只读凭据保存在服务器部署用户的 Docker 配置中。

验收：Secret 名称拼写准确、SSH key 非交互登录测试通过、host key 已独立核验。不要把 Secret 的值写入本清单。

## 9. CD-07：合并并观察 Actions

合并前复核 CD-02 到 CD-06 都已标记 `已完成`。然后合并 PR 到 `main`。

在 GitHub Actions 查看：

1. `CI` 对合并到 `main` 的 push 运行并成功。
2. 随后 `CD` 发布 SHA 镜像并运行 SSH 部署。
3. `publish` 和 `deploy` job 均成功。

CD 会跳过旧于当前 `main` HEAD 的 CI 结果，避免旧提交覆盖新版本。若 Secrets 是合并后才配置的，在补齐后从 Actions 页面重跑失败的 CD job。

## 10. CD-08：首轮部署后验证

首轮成功后，工作流会使用以下 Compose 文件，**不再叠加 `compose.debug.yml`**：

- `docker-compose.yml`
- `docker-compose.public.yml`
- `compose.server.yml`

它会将 App 和 Keycloak 端口限制到 loopback、取消 Postgres 的宿主机端口发布，并为长运行容器设置重启策略。确认 Cloudflare Tunnel 仍可访问 loopback origin。

在服务器检查：

```bash
cd /opt/triagedeck
docker compose \
  -f docker-compose.yml \
  -f docker-compose.public.yml \
  -f compose.server.yml \
  --profile kafka \
  --profile redis \
  ps

grep '^TRIAGEDECK_IMAGE_TAG=' .env
curl -fsS http://127.0.0.1:8080/actuator/health
curl -fsS https://app.kevivian.com/actuator/health
curl -fsS https://auth.kevivian.com/realms/triagedeck/.well-known/openid-configuration
```

验收标准：

- App 本机与公网 `/actuator/health` 的状态为 `UP`。
- OIDC discovery 的 `issuer` 是 `https://auth.kevivian.com/realms/triagedeck`。
- `.env` 中 App 镜像 tag 是本次合并的 commit SHA。
- Compose 状态显示长运行服务正常；`kafka-init` 是一次性任务，成功后退出是正常现象。
- App/Keycloak 仅监听 loopback，Postgres 没有宿主机发布端口，Cloudflare Tunnel 服务正常。

记录 CD Actions run 链接、部署 SHA、验证时间和结果，再将 CD-08 标为 `已完成`。

## 11. CD-09：故障处理与问题关闭

| 现象 | 处理顺序 |
|---|---|
| `publish` 失败 | 查看 build/push 日志；核对 CI 结论、`packages: write` 权限和 GHCR package 仓库访问权限 |
| SSH 无法连接 | 核对 `DEPLOY_HOST`、`DEPLOY_USER`、可选 `DEPLOY_PORT`、防火墙、私钥公钥配对和 `DEPLOY_KNOWN_HOSTS` |
| 服务器拉取 GHCR 失败 | 以部署用户重测 `docker pull ghcr.io/kuiwa/triagedeck:latest`；确认该用户的 GHCR 只读认证 |
| 脚本报告找不到 App 容器 | 确认 `/opt/triagedeck`、Compose project 和服务名与正在运行的服务一致；先恢复并验证 App，之后再重试 |
| 本机健康失败 | 检查 Compose 状态和 `app`、`postgres`、`keycloak`、`kafka`、`redis` 日志；确认自动回滚结果 |
| 本机健康正常但公网检查失败 | 检查 Cloudflare Tunnel、App/Auth Public Hostname origin、DNS/网络和 OIDC issuer |
| 数据库迁移相关故障 | 自动回滚不还原数据库；先保留现场、确认备份，再按数据库恢复流程处理 |

查看日志时只输出必要的容器日志，不打印 `.env`、环境变量、Token、密码、请求体或完整敏感数据。若脚本回滚后健康检查仍失败，不要反复重跑部署；先登记问题并恢复服务。

### 问题记录表

每发现一个问题新增一行；解决后填写处理方法及验证证据，状态改为 `已解决`。如需暂缓，写明阻塞原因和下一步负责人。

| ID | 日期 | 关联步骤 | 问题/影响 | 状态 | 解决方式 | 验证证据/链接 |
|---|---|---|---|---|---|---|
| CD-I01 | 2026-12-03 | CD-02、CD-03 | `deploy` 可 SSH 登录，但不能访问 Docker socket；因此不能执行备份、Compose 或 Docker 操作 | 阻塞 | 管理员确认权限后，将部署用户加入 Docker 组并重新登录；复验 `id -nG` 和 `docker info`。Docker 组具有高权限 | 工作区 SSH 以 `deploy` 登录成功；该用户运行 Docker API 返回 permission denied |
| CD-I02 | 2026-12-03 | CD-02、CD-08 | `/opt/triagedeck` 当前归属/权限不满足部署用户写入要求；运行配置文件权限也需收紧。具体权限值不记录在公开仓库 | 阻塞 | 管理员确认目录用途后，调整部署目录及待替换 Compose 文件的写入归属，并将 `.env` 限制为仅部署/服务账户可读写；不要更改或记录密钥值 | 只读检查显示部署目录由其他账户拥有；部署脚本需要在目录内替换 Compose 文件并原子更新 `.env` |
| CD-I03 | 2026-12-03 | CD-02、CD-08 | `.env` 中没有 `TRIAGEDECK_IMAGE_TAG`；标准 Compose `config` 因必需变量缺失而失败 | 阻塞 | 在服务器 `.env` 中补一条且仅一条 `TRIAGEDECK_IMAGE_TAG=latest` 作为首轮基线，再以部署用户验证标准 Compose config | 只统计变量行数并运行 Compose config；未读取或记录 `.env` 内容 |
| CD-I04 | 2026-12-03 | CD-04 | 服务器以 `ubuntu` 用户拉取 `ghcr.io/kuiwa/triagedeck:latest` 时，下载 blob 请求超时；不是明确的认证拒绝，权限状态仍未确认 | 阻塞 | Docker 权限问题修复后重试直接 GHCR 拉取；核对服务器对 GHCR blob 存储的出站网络。不要把签名下载 URL 或 token 写入记录 | `docker pull` 部分下载后因远端 blob 响应超时失败；运行中的服务未重建 |
| CD-I05 | 2026-12-03 | CD-02、CD-08 | App 本机与公网 health 为 `UP`；公网 Keycloak OIDC 未通过：服务器侧出现证书主机名不匹配，工作区侧连接被重置 | 阻塞 | 管理员检查 Cloudflare Auth Public Hostname、Tunnel origin、证书与 DNS；修复后验证 OIDC issuer 精确匹配预期值。不使用 `curl -k` 绕过证书验证 | 服务器 `curl` TLS 校验失败；工作区 `curl` 连接重置。未验证 OIDC issuer |
| CD-I06 | 2026-12-03 | CD-02、CD-08 | 未发现处于 active 状态的预期 Cloudflare Tunnel systemd unit；公网 App 当前仍可访问，实际 connector 来源需确认 | 阻塞 | 管理员确认服务器实际 Tunnel unit/connector 和两条 Public Hostname origin，再执行 health/OIDC 检查 | 只读 systemd 检查未发现 active 的 `cloudflared*` unit |
| CD-I07 | 2026-12-03 | CD-02、CD-08 | 当前运行的是调试 Compose，App 和 Keycloak 使用较宽的宿主机端口绑定；首轮标准部署尚未执行 | 阻塞 | 在首轮部署前确认云防火墙未开放这些服务端口；完成前置条件后切换至标准 `compose.server.yml`，复核仅 loopback 绑定 | 只读 `docker compose ps` 显示服务使用调试配置的 host bindings |

## 12. 完成记录

| 项目 | 记录 |
|---|---|
| 首次成功部署时间 | 尚未部署 |
| 部署 commit SHA | 尚未部署 |
| GitHub Actions CD run | 尚未触发；PR #9 的 CI `test` 对 `cf865fb` 成功 |
| App 本机 health | `UP`，2026-12-03（部署前现状） |
| App 公网 health | `UP`，2026-12-03（部署前现状） |
| OIDC issuer | 尚未验证；TLS/连接问题见 CD-I05 |
| 数据库备份位置（不含备份内容） | 尚未备份 |
| 遗留问题/后续动作 | 解决 CD-I01～CD-I07 后再合并部署 PR |
