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
| CD 实现 | PR #9 已打开；分支已推送，核验时远端 head 与本地一致，`test` 检查成功 |
| 工作流触发 | `main` 上的 CI 成功后触发 CD；PR 本身不部署 |
| 部署方式 | GitHub-hosted Actions 经 SSH 部署，固定校验 SSH host key |
| 部署镜像 | 提交 SHA 标签；`latest` 仅作便利标签，不能作为回滚依据 |
| 服务器配置切换 | 首次成功部署会从临时 `compose.debug.yml` 切到标准 Compose 文件组合 |
| 最近验证时间 | 2026-12-03；SSH 可登录 `deploy`，Docker 权限、标准 Compose 校验及服务器本地数据库备份已通过。App health 为 `UP`；官方 GHCR 直拉、OIDC TLS 与公网端口仍有阻塞；代理镜像已验证 |
| GitHub Actions Secrets | Secret 值不可由工作流/API读取；配置状态仍需仓库管理员确认 |

服务器文档记录的当前状态是临时调试 Compose 覆盖。执行前请重新确认实际状态；在首轮部署成功前，按调试 Compose 文件组合操作，切勿只用基础 Compose 文件启动服务。

### 当前交接：谁来做什么（2026-12-03）

**现在需要你/仓库管理员执行 A-C，并对 D 作一次选择。** 其余服务器复测和更新本清单由助手继续处理。不要合并 PR，也不要切换 Compose。

#### A. 你：把服务器备份复制到服务器外并加密

目标：把两份 SQL dump 从服务器复制到自己的 Mac，生成加密副本，再放入你已批准的异地备份位置。文件名和预期大小：

- `triagedeck-20261203T042400Z.sql`：33,166 bytes
- `keycloak-20261203T042400Z.sql`：316,619 bytes

在 Mac 终端运行；按提示输入 `.local/server-ssh.sh` 中 `ubuntu@...` 对应的主机地址（只输入主机地址，不带 `ubuntu@`）。主机地址只在本机 shell 使用，不要提交到仓库：

```bash
set -e
printf 'Server host from .local/server-ssh.sh: '
read -r SERVER_HOST
: "${SERVER_HOST:?Server host is required}"
mkdir -p -m 700 "$HOME/triagedeck-backups"
chmod 700 "$HOME/triagedeck-backups"
scp -i "$HOME/.ssh/id_ed25519" \
  "ubuntu@${SERVER_HOST}:/home/ubuntu/triagedeck-backups/triagedeck-20261203T042400Z.sql" \
  "$HOME/triagedeck-backups/"
scp -i "$HOME/.ssh/id_ed25519" \
  "ubuntu@${SERVER_HOST}:/home/ubuntu/triagedeck-backups/keycloak-20261203T042400Z.sql" \
  "$HOME/triagedeck-backups/"
chmod 600 "$HOME/triagedeck-backups/"*.sql
stat -f '%Lp %z %N' "$HOME/triagedeck-backups/"*.sql
shasum -a 256 "$HOME/triagedeck-backups/"*.sql
ssh -i "$HOME/.ssh/id_ed25519" "ubuntu@${SERVER_HOST}" \
  'sha256sum /home/ubuntu/triagedeck-backups/triagedeck-20261203T042400Z.sql /home/ubuntu/triagedeck-backups/keycloak-20261203T042400Z.sql'
```

验收应显示两份文件大小与上表一致、权限为 `600`，并确认本地 `shasum` 与服务器 `sha256sum` 对应文件的哈希一致。然后在 Mac 上加密并验证加密副本；OpenSSL 会交互式提示输入口令，口令不要放进命令、聊天或备份同目录：

```bash
set -euo pipefail
for f in "$HOME/triagedeck-backups/"*.sql; do
  openssl enc -aes-256-cbc -pbkdf2 -iter 200000 -salt \
    -in "$f" -out "$f.enc"
  openssl enc -d -aes-256-cbc -pbkdf2 -iter 200000 \
    -in "$f.enc" | cmp - "$f"
done
chmod 600 "$HOME/triagedeck-backups/"*.sql.enc
```

把两份 `.sql.enc` 上传到你已批准的加密异地存储；口令单独放入密码管理器。保留服务器原备份，直到异地副本已确认可取回。回复时只需说“备份已加密并上传”，不要发送备份、口令或存储凭据。

#### B. 你：修复 Cloudflare Auth 域名路由

目标：`auth.kevivian.com` 不再直连服务器 IP，TLS 证书覆盖 `auth.kevivian.com`，最终 OIDC issuer 精确为 `https://auth.kevivian.com/realms/triagedeck`。

在 Cloudflare Zero Trust 控制台操作：

1. 打开 **Networks → Tunnels**，选择服务器的 `triagedeck` Tunnel。
2. 在 **Public Hostnames** 添加或修正 `auth.kevivian.com`，Service 指向 `http://127.0.0.1:8081`。不要猜 Tunnel UUID。
3. 确认该 hostname 使用 Tunnel 管理的 DNS/CNAME；移除或替换当前指向服务器公网 IP 的旧 `A` 记录，避免同时保留冲突记录。
4. 确认 Cloudflare edge certificate 对 `auth.kevivian.com` 已生效。保留现有 App 路由；不要在本步骤改 Compose 或服务器防火墙。

完成后回复“Auth DNS/hostname 已改好”。**助手接着**先只读复验 DNS/TLS；确认 hostname 与证书正确后，才启用已安装的 `cloudflared-triagedeck.service` 并运行以下验收，不需要你再执行服务器命令：

```bash
systemctl is-active cloudflared-triagedeck.service
curl -fsS https://auth.kevivian.com/realms/triagedeck/.well-known/openid-configuration \
  | python3 -c 'import json,sys; print(json.load(sys.stdin)["issuer"])'
```

预期分别为 `active` 和 `https://auth.kevivian.com/realms/triagedeck`。若 Cloudflare 控制台没有 `triagedeck` Tunnel 或无法设置 hostname，停止该步骤，只回复控制台显示的非秘密错误信息。

#### C. 你/仓库管理员：只确认 GitHub Actions Secret 名称

打开 GitHub 仓库 **Settings → Secrets and variables → Actions**，确认以下四个 repository secrets 均存在：

- `DEPLOY_HOST`
- `DEPLOY_USER`
- `DEPLOY_SSH_PRIVATE_KEY`
- `DEPLOY_KNOWN_HOSTS`

`DEPLOY_PORT` 可选，未配置时工作流使用 `22`。不要把任何 Secret 值发给助手或写入文档；回复“4 个必需名称均存在”，或只列缺少的名称。

#### D. 你：决定自动部署的服务器拉取地址

目前自动部署用 `ghcr.io`；服务器直拉反复超时。你建议的 `ghcr.docker.proxy.net` 在服务器 DNS 返回 `SERVFAIL`；修正为 `ghcr.dockerproxy.net` 后，`deploy` 已成功拉取 `latest`，且 Linux/amd64 manifest、config、8 个 layer digests 与官方 GHCR 完全一致。

请选择一项：

- **保持官方 `ghcr.io`（不改代码）**：先修复服务器到 GHCR blob 存储的网络，再由助手复验。
- **授权自动部署也使用 `ghcr.dockerproxy.net`**：助手会修改服务器部署 Compose/脚本的拉取与回滚地址，并验证 commit-SHA tag 和 rollback 流程。构建仍发布到官方 GHCR；服务器运行时镜像下载改经该代理。当前只验证过 `latest` 内容一致，SHA tag 必须另行验收。

在你选择前，助手不会更改自动部署镜像源。

#### 助手继续处理；你无需运行这些命令

你可以一次完成 A/B/C 后统一回复；如果其中一项先完成，也可以先报告该项，助手会立刻处理依赖已满足的工作，不要求等另外两项：

1. 收到 B 完成后，助手启用已安装的 Tunnel 服务，复测 OIDC issuer 和 App health，并记录命令/返回。
2. 代理镜像已拉取并核验内容一致；自动部署的镜像源取决于 D 的选择。助手不会继续盲目重复已超时的官方直拉；见 CD-I04。
3. 收到 A/C 完成后，助手更新备份与 Secrets 状态；Secret 值仍不需要也不应提供。
4. 若选择让自动部署改用代理，助手会先修改并验证 Compose/部署脚本的拉取与回滚镜像地址，以及未来 SHA tag 可用性；未获确认前不改镜像源。
5. 只有异地备份、实际部署所用的 GHCR 路径和 OIDC 均通过后，才安排标准 Compose/端口切换。该操作会重启服务；切换前会向你明确维护窗口并取得确认。
6. 通过后更新阻塞项状态并给出 PR 合并验收清单。PR #9 仍未合并；**不要在上述阻塞项解除前合并**。

你完成 A/B/C 并选择 D 后，用一条回复按此模板报告即可（不含任何秘密值）：

```text
备份：已加密并上传到异地存储
Auth：hostname/DNS 已更新
Actions Secrets：4 个必需名称均存在（或列出缺少的名称）
部署镜像源：保持官方 GHCR / 授权服务器拉取改用代理
```

## 2. 执行总览

| ID | 项目 | 状态 | 证据/备注 |
|---|---|---|---|
| CD-01 | 将部署实现推送到 GitHub 并创建 PR | 已完成 | PR #9 已开；分支已推送，核验时远端 head 与本地一致，`test` 检查成功 |
| CD-02 | 检查服务器前置条件与当前运行状态 | 阻塞 | `deploy` Docker 权限、目录写入权限、`.env` tag 和标准 Compose 校验已通过；仍运行调试 Compose，UFW 对公网开放 8080/8081，OIDC TLS 失败；见 CD-I05、CD-I07 |
| CD-03 | 完成 PostgreSQL 与 Keycloak 数据库备份 | 进行中 | 已在服务器 `/home/ubuntu/triagedeck-backups` 生成两份权限 `600` 的 SQL dump；仍需复制到服务器外安全位置 |
| CD-04 | 确认部署用户可以拉取部署所需镜像 | 阻塞 | 代理 `ghcr.dockerproxy.net` 拉取成功且内容与官方一致；部署脚本仍用 `ghcr.io`，其直拉超时，见 CD-I04 |
| CD-05 | 配置部署 SSH 公钥并验证 SSH 主机指纹 | 进行中 | 本工作区已通过 SSH 以 `deploy` 登录并验证 Docker 可用；GitHub Actions 使用的私钥/host key secrets 尚未确认 |
| CD-06 | 在 GitHub 仓库配置 Actions Secrets | 未验证 | Secret 值不可读取，需仓库管理员确认配置情况 |
| CD-07 | CI 通过后合并 PR 到 `main` | 未开始 | PR #9 仍打开、未合并；核验时最新 head 的 `test` check 成功 |
| CD-08 | 检查 CD、服务器健康状态和标准 Compose 切换结果 | 阻塞 | 尚未部署；标准 Compose 校验已通过，但公网 OIDC TLS 校验失败，且服务端口仍绑定公网地址；见 CD-I05、CD-I07 |
| CD-09 | 如有失败，登记问题并验证修复 | 进行中 | 已登记 CD-I01～CD-I07 |

完成一项后，将该项状态改为 `已完成`，并记录时间、Actions run 链接、commit SHA 或服务器检查结果。不要把秘密值记入证据栏。

## 3. CD-01：推送实现并创建 PR

实现提交为 `cf865fb`，后续包含部署清单与服务器验证结果的提交已推送。核验时 PR #9 的远端 head 与本地分支一致，最新 `test` 检查成功。以后每次文档或实现提交后，仍需推送并确认 PR checks：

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

在服务器上以**部署用户**测试工作流实际使用的官方 GHCR 地址：

```bash
docker pull ghcr.io/kuiwa/triagedeck:latest
```

若镜像为私有且拉取提示未授权，用只具备 `read:packages` 权限的凭据登录。凭据在交互提示中输入，不要放进命令参数：

```bash
docker login ghcr.io -u GITHUB_USERNAME
```

成功标准：部署用户可以拉取 `ghcr.io/kuiwa/triagedeck`。代理拉取记录（2026-12-03）：文档中的 `ghcr.docker.proxy.net` 在服务器 DNS 返回 `SERVFAIL`；去掉多余的点后，`ghcr.dockerproxy.net` 可用，拉取成功，Linux/amd64 manifest、config 和全部 layer digests 与官方 GHCR 相同。

**但代理成功不等于 CD 路径通过**：当前 `compose.server.yml` 与 `scripts/deploy-server.sh` 仍使用 `ghcr.io`，直接拉取 blob 曾多次超时。若决定让 CD 改用代理，必须一并验证不可变 commit-SHA tag、rollback tag 和完整部署流程；未经明确授权不要改自动部署镜像源。当前仍标为 `阻塞`。

代理拉取复测命令和返回（以 `deploy` 身份执行）：

```bash
docker pull ghcr.dockerproxy.net/kuiwa/triagedeck:latest
```

返回成功，digest 为 `sha256:3170e77474fe263c71148848c97d0ccbdda74e7fff7285a952fbde63f35409e5`，状态为 `Downloaded newer image`。直接地址 `ghcr.io` 的重复拉取仍超时；错误域名 `ghcr.docker.proxy.net` 的 DNS 返回 `SERVFAIL`。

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
| CD-I01 | 2026-12-03 | CD-02、CD-03 | `deploy` 起初不能访问 Docker socket，无法执行 Compose 或 Docker 操作；该账户原已属于 `sudo` 组 | 已解决 | 经用户授权将 `deploy` 加入 `docker` 组；Docker 组具有近似 root 的高权限。现有 `sudo` 组成员资格未变更 | 新 SSH 会话以 `deploy` 登录，`id -nG` 含 `docker`，`docker info` 返回版本 `29.10.1`；sudoers 列出该用户可运行全部命令，未确认是否有密码提示 |
| CD-I02 | 2026-12-03 | CD-02、CD-08 | 部署目录不可由 `deploy` 写入，且 `.env` 原权限过宽 | 已解决 | `/opt/triagedeck` 设为 `ubuntu:deploy`、模式 `2775`；`.env` 设为 `ubuntu:deploy`、模式 `640`；未读取或修改任何秘密值 | `deploy` 写入目录/读取 `.env` 检查通过；部署所需 Compose 文件权限已验证 |
| CD-I03 | 2026-12-03 | CD-02、CD-08 | `.env` 起初没有 `TRIAGEDECK_IMAGE_TAG`，标准 Compose 无法配置 | 已解决 | 仅追加一条 `TRIAGEDECK_IMAGE_TAG=latest`；未启动或重启服务 | tag 行数为 1；以 `deploy` 运行标准 Compose `config --quiet` 成功 |
| CD-I04 | 2026-12-03 | CD-04 | `ghcr.io/kuiwa/triagedeck:latest` 直拉 blob 多次超时；文档原写的 `ghcr.docker.proxy.net` DNS 为 `SERVFAIL` | 阻塞 | `ghcr.dockerproxy.net`（无额外点）已成功拉取；后续需修复官方 GHCR blob 直连，或经授权把 CD 拉取路径改为代理并验证 SHA/rollback tag | `docker pull ghcr.dockerproxy.net/kuiwa/triagedeck:latest` 成功，返回 digest `sha256:3170e77474fe263c71148848c97d0ccbdda74e7fff7285a952fbde63f35409e5`；官方与代理的 Linux/amd64 manifest、config、8 个 layer digests 完全一致；未重启服务 |
| CD-I05 | 2026-12-03 | CD-02、CD-08 | App 本机/公网 health 为 `UP`；`auth.kevivian.com` 解析到服务器公网 IP，TLS 证书仅含 `app.kevivian.com` SAN，OIDC TLS 校验失败 | 阻塞 | 管理员在 DNS/Cloudflare 配置正确的 Auth hostname/Tunnel 路由与有效证书；修复后核对 OIDC issuer 精确匹配预期值。不使用 `curl -k` | 服务器证书检查显示 CN/SAN 为 `app.kevivian.com`；Auth discovery TLS 失败 |
| CD-I06 | 2026-12-03 | CD-02、CD-08 | `cloudflared-triagedeck.service` 已安装但处于 disabled/inactive；受保护的 token 环境文件存在，未读取其内容 | 阻塞 | 先确认 Cloudflare DNS/hostname 路由指向与服务用途，再决定是否启用 connector；启用可能改变公网流量路径 | `systemctl` 显示 unit disabled/inactive；未启动服务或读取 token |
| CD-I07 | 2026-12-03 | CD-02、CD-08 | 仍运行调试 Compose：App/Keycloak 绑定 `0.0.0.0:8080/8081`，UFW 也对 Anywhere 放行 8080/8081；云防火墙状态未知 | 阻塞 | 已生成服务器本地数据库备份，尚需异地保存；确认维护窗口后再切换标准 `compose.server.yml`，验证仅 loopback 绑定并确认云防火墙关闭服务端口 | `docker ps` 显示公网绑定；`ufw status` 显示 8080/8081 Anywhere 放行 |

## 12. 完成记录

| 项目 | 记录 |
|---|---|
| 首次成功部署时间 | 尚未部署 |
| 部署 commit SHA | 尚未部署 |
| GitHub Actions CD run | 尚未触发；PR #9 的 CI `test` 对 `cf865fb` 成功 |
| App 本机 health | `UP`，2026-12-03（部署前现状） |
| App 公网 health | `UP`，2026-12-03（部署前现状） |
| OIDC issuer | 尚未验证；TLS/连接问题见 CD-I05 |
| 数据库备份位置（不含备份内容） | `/home/ubuntu/triagedeck-backups`（PostgreSQL 与 Keycloak SQL dump，权限 `600`；待异地保存） |
| 遗留问题/后续动作 | 解决 CD-I04～CD-I07，完成备份并确认部署 Secrets/可接受的维护窗口后再合并部署 PR |
