# GitHub CD 服务器部署执行清单

> ⚠️ **本文已停用。** 最新、只讲 CD 的清单见 [cd-deployment.md](./cd-deployment.md)。本文仅保留为历史记录（含公网入口排查过程）。
> 文中提到的 `docker-compose.public.yml` / `compose.debug.yml` 已删除，Compose 只剩 `docker-compose.yml`（手工启动）与 `compose.server.yml`（服务器/CD），见 cd-deployment.md §0。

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
| 最近验证时间 | 2026-12-03 15:30；SSH 可登录 `deploy`，Docker 权限、标准 Compose 校验、服务器本地数据库备份、官方 GHCR 直拉均已通过。**根因**：腾讯云按 SNI 拦截未备案域名——域名 SNI 到 443 被 reset（境内/境外均如此），SNI=IP 可 200，HTTP 对境外返回 webblock。Cloudflare Tunnel 曾启用验证可用，但按用户要求（延迟太大）**已停用**；公网入口待从 B1–B4 选择 |
| GitHub Actions Secrets | Secret 值不可由工作流/API读取；配置状态仍需仓库管理员确认 |

服务器文档记录的当前状态是临时调试 Compose 覆盖。执行前请重新确认实际状态；在首轮部署成功前，按调试 Compose 文件组合操作，切勿只用基础 Compose 文件启动服务。

### 当前交接：谁来做什么（2026-12-03 15:30 更新）

**结论（2026-12-03 15:45）：Tunnel 已按你的要求停用，但 CD 现在还不能直接合并。** `scripts/deploy-server.sh` 仍把公网 `https://app.kevivian.com/...` 与 `https://auth.kevivian.com/...` 作为硬判据（`check_public_health` / `check_oidc_discovery` / `wait_for_health`）；公网入口未打通时**合并 PR #9 会失败并自动回滚**。请先在「甲：把判据改为本地校验」与「乙：先修公网入口」之间选一个；**决定前不要合并 PR #9**。D（镜像源）已解决，不需要决策。

**本次查明的根因（决定了后面所有步骤）**：这台服务器是腾讯云大陆节点，`kevivian.com` 未做 ICP 备案，腾讯云对外网入站做了拦截——境外节点 HTTP 会被 302 到 `https://dnspod.qcloud.com/static/webblock.html?d=<域名>`，HTTPS 直接 `Connection reset by peer`（2026-12-03 15:0x 用 check-host.net 的 6 个境外节点复测，HTTP 全部 302，HTTPS 全部 reset；境内 HTTP 可直连 nginx，境内 HTTPS 同样被 reset）。这直接导致：

- Let's Encrypt HTTP-01（从境外校验）不可能通过，`auth.kevivian.com` 证书无法签发（两次尝试分别被校验节点连到 `43.174.225.201` / `43.174.224.202`，都是腾讯 EdgeOne 的拦截页）；
- GitHub Actions 的 runner 在境外，`deploy-server.sh` 里的公网 health 与 OIDC discovery 检查必然失败，部署会自动回滚。

**Cloudflare Tunnel 曾于 14:54 启用并验证连接正常（4 条 QUIC），但用户在 15:22 明确要求停用（延迟太大），助手已执行 `systemctl disable --now cloudflared-triagedeck.service` 回滚（现为 `disabled`/`inactive`）。**

不走 Tunnel 时的实测事实（2026-12-03 15:25）：

- `https://app.kevivian.com`（SNI=域名）→ `Connection reset`，境内、境外都一样；
- `https://1.15.146.245`（SNI=IP，`curl -k`）→ `200` → 证明是**按 SNI 拦截未备案域名**，不是证书或端口问题；
- `http://1.15.146.245:8080/actuator/health` → `200`（8080 可直连）；
- `8443` 已在服务器 nginx/UFW 就绪并通过本机校验，但外部连接超时 → 腾讯云**安全组**未放行。

替代入口方案见 B（与 CD 无关，另排期）。

#### 服务器当前遗留改动（等你决定保留或回滚；助手未自行回滚）

| 路径/项 | 当前状态 | 作用 | 建议 |
|---|---|---|---|
| `/etc/nginx/sites-available/triagedeck-auth`（已 enable） | auth 域名 HTTP 80 站点：`/.well-known/` 走 `/var/www/certbot`，其余 301 到 https | 为 auth 证书准备的站点；证书未签发 | 可保留（无害）或删除 |
| `/etc/nginx/sites-available/td-tls8443`（已 enable） | 监听 `0.0.0.0:8443`，`return 200 "tls8443-ok"` | 验证 8443 能否绕过 SNI 拦截 | 不做 B1 建议删除 |
| `ufw allow 8443/tcp` | 已放行 | 配合 8443 测试 | 不做 B1 建议删除 |
| `/var/www/certbot` | 空目录 | ACME webroot | 可保留 |
| `/etc/nginx/backup/triagedeck.<时间戳>` | 原站点文件备份 | 回滚用 | 保留 |
| `/etc/letsencrypt/live/auth.kevivian.com` | 不存在（两次 HTTP-01 均失败） | — | 无需处理 |

证据：`ss -lntp` 显示 `0.0.0.0:8443`；`curl --resolve app.kevivian.com:8443:127.0.0.1 https://app.kevivian.com:8443/` → `tls8443-ok`；同一请求从外部（Mac）超时（腾讯云安全组未放行 8443）。

**助手未执行任何回滚。** 请回复“保留 8443 / 删除 8443”“保留 auth 站点 / 删除 auth 站点”。

#### A. 你：加密备份并上传异地（复制步骤已完成）

**已完成（助手，2026-12-03 14:38）**：两份 dump 已从服务器复制到 Mac 的 `~/triagedeck-backups/`，权限 `600`，本地 `shasum -a 256` 与服务器 `sha256sum` 一致：

| 文件 | 大小 | SHA-256 |
|---|---|---|
| `triagedeck-20261203T042400Z.sql` | 33,166 bytes | `cc48e04a0c5249bcf270dd54d3fc42fc3ff37ba5b68c1e4223246c06541072a6` |
| `keycloak-20261203T042400Z.sql` | 316,619 bytes | `24981ed60d7dcdfae7558569d0acde2578f379a660da0db6d72c2baead22361e` |

**仍需你执行（约 2 分钟）**：在 Mac 终端运行下面命令加密并回读校验；OpenSSL 会交互提示输入口令，口令不要写进命令、聊天或与备份同目录：

```bash
set -euo pipefail
for f in "$HOME/triagedeck-backups/"*.sql; do
  openssl enc -aes-256-cbc -pbkdf2 -iter 200000 -salt \
    -in "$f" -out "$f.enc"
  openssl enc -d -aes-256-cbc -pbkdf2 -iter 200000 \
    -in "$f.enc" | cmp - "$f"
done
chmod 600 "$HOME/triagedeck-backups/"*.sql.enc
ls -l "$HOME/triagedeck-backups/"
```

然后把两份 `.sql.enc` 上传到你已批准的加密异地存储，口令单独放进密码管理器；服务器原备份先保留。回复“备份已加密并上传”即可，不要发送口令、备份内容或存储凭据。

#### B. （与 CD 无关，另排期）你：决定公网入口；Tunnel 已按你的要求停用

请从下面选一条，选定后由助手实现与验收：

| 方案 | 延迟 | 需要你做什么 | 代价 |
|---|---|---|---|
| **B1 非标端口 HTTPS（最快，推荐先试）** | 最低（直连，与现在一致） | 腾讯云控制台给实例安全组放行 `TCP:8443`（约 1 分钟） | URL 带 `:8443`；需验证 8443 不在 SNI 拦截范围 |
| **B2 完成 ICP 备案** | 最低 | 走备案流程（通常数周） | 最干净，时间最长 |
| **B3 香港/境外反代** | 中（约 30–60ms） | 提供一台香港 VPS 的登录方式 | 多一跳，需长期维护 |
| **B4 暂不处理公网入口** | — | 什么都不用做 | 助手把 CD 健康检查改为服务器本地校验，先跑通自动部署；公网 HTTPS 仍不可用 |

**若选 B1（推荐）**：腾讯云控制台 → 实例 → 安全组 → 入站规则 → 添加 `TCP:8443`（来源 `0.0.0.0/0`），然后回复“8443 已放行”。助手已在本机完成：

```text
# 服务器当前状态（助手已验证）
nginx 监听 0.0.0.0:8443（临时测试块，返回 tls8443-ok）
ufw allow 8443/tcp 已放行
curl --resolve app.kevivian.com:8443:127.0.0.1 https://app.kevivian.com:8443/  →  tls8443-ok
# 外部（Mac）→ https://app.kevivian.com:8443/  →  连接超时（安全组未放行）
```

放行后助手立即复验：

```bash
curl -sS -m 10 --resolve app.kevivian.com:8443:1.15.146.245 \
  -w '\nHTTP %{http_code}\n' https://app.kevivian.com:8443/
```

- 若返回 `200` → 说明 8443 可绕过 SNI 拦截，助手随即把 nginx 8443 改成正式反代（app→8080、`/realms|/resources|/admin`→8081），再给证书与 issuer 方案；
- 若仍是 `reset` → 说明拦截覆盖所有端口，B1 作废，改选 B2/B3/B4。

> 证书现状：`app.kevivian.com` 的 Let's Encrypt 证书有效至 2027-03-02，可直接用于 8443；`auth.kevivian.com` 目前没有证书，且 HTTP-01 已被拦截，若要保留 auth 域名，只能用 DNS-01（需要 Cloudflare API Token 或手工加 TXT 记录）。

#### C. 你/仓库管理员：确认 GitHub Actions Secret 名称（最后一次）

打开 GitHub 仓库 **Settings → Secrets and variables → Actions**，确认以下四个 repository secrets 均存在：

- `DEPLOY_HOST`
- `DEPLOY_USER`
- `DEPLOY_SSH_PRIVATE_KEY`
- `DEPLOY_KNOWN_HOSTS`

`DEPLOY_PORT` 可选，未配置时工作流使用 `22`。不要把任何 Secret 值发给助手或写入文档；回复“4 个必需名称均存在”，或只列缺少的名称。

#### D. 已解决：不改镜像源，继续用官方 `ghcr.io`

2026-12-03 14:39，助手以 `deploy` 身份在服务器重试官方直拉，**成功**：

```bash
sudo -u deploy docker pull ghcr.io/kuiwa/triagedeck:latest
# Digest: sha256:3170e77474fe263c71148848c97d0ccbdda74e7fff7285a952fbde63f35409e5
# Status: Downloaded newer image for ghcr.io/kuiwa/triagedeck:latest
sudo -u deploy docker pull ghcr.io/kuiwa/triagedeck:latest
# Status: Image is up to date（说明官方 manifest 可正常解析）
```

该 digest 与之前代理拉取的 digest 完全一致。结论：**不需要改成 `ghcr.dockerproxy.net`，`compose.server.yml` 与 `deploy-server.sh` 保持官方 `ghcr.io`**。你不需要再做选择。

#### 助手已完成（本次轮次，无需你操作）

1. 曾启用 `cloudflared-triagedeck.service` 验证可用（`active`，4 条 QUIC），随后按用户要求 `disable --now` 回滚；现为 `disabled`/`inactive`。
2. 复验官方 GHCR 直拉成功（CD-I04 关闭）。
3. 把两份数据库备份复制到 Mac 并比对哈希一致（A 项剩余仅加密与上传）。
4. 校验仓库内标准 Compose 组合（`docker-compose.yml` + `docker-compose.public.yml` + `compose.server.yml`）在本地与服务器均可 `config --quiet` 通过。
5. 为 `auth.kevivian.com` 预置了 nginx 站点文件（`/etc/nginx/sites-available/triagedeck-auth`，原文件已备份到 `/etc/nginx/backup/`）；因腾讯云拦截导致 Let's Encrypt HTTP-01 校验失败，**该证书暂不可用**。另在 8443 建了临时 TLS 测试块（`sites-available/td-tls8443`）并放行 UFW 8443，等待外部验证。

#### 你做完 A/B/C 之后：先别合并，等助手复验

回复 A、B、C 中任意一项的进展，助手会立刻做对应复验并更新本清单。**只有 A/B/C 都有结论后，才需要你确认维护窗口并合并 PR #9**（合并即触发首次 CD，会重启服务、把 issuer 切到 `auth.kevivian.com`、把端口收回到 loopback）。若选 B4，助手会先把 CD 的健康检查改成本地校验，再走合并。合并前助手会再给你一份合并前检查清单。

汇报模板（不含任何秘密值）：

```text
备份：已加密并上传到异地存储
入口：选 B1（8443 已放行）/ B2（备案中）/ B3（香港 VPS 已备好）/ B4（先不管公网入口）
Actions Secrets：4 个必需名称均存在（或列出缺少的名称）
```

## 2. 执行总览

| ID | 项目 | 状态 | 证据/备注 |
|---|---|---|---|
| CD-01 | 将部署实现推送到 GitHub 并创建 PR | 已完成 | PR #9 已开；分支已推送，核验时远端 head 与本地一致，`test` 检查成功 |
| CD-02 | 检查服务器前置条件与当前运行状态 | 阻塞 | `deploy` Docker 权限、目录写入权限、`.env` tag 和标准 Compose 校验已通过；Tunnel 已验证可用后按用户要求停用。仍运行调试 Compose，UFW 对公网开放 8080/8081；入口阻塞为腾讯云 SNI/未备案拦截，待选定 B1–B4；见 CD-I05、CD-I07 |
| CD-03 | 完成 PostgreSQL 与 Keycloak 数据库备份 | 进行中 | 服务器两份 dump 已复制到 Mac `~/triagedeck-backups/`，大小与 SHA-256 一致；剩余加密并上传异地（用户执行，见 A） |
| CD-04 | 确认部署用户可以拉取部署所需镜像 | 已完成 | 2026-12-03 14:39 以 `deploy` 直拉 `ghcr.io/kuiwa/triagedeck:latest` 成功，digest `sha256:3170e774…09e5`，与代理一致；保持官方 `ghcr.io`，见 CD-I04 |
| CD-05 | 配置部署 SSH 公钥并验证 SSH 主机指纹 | 进行中 | 本工作区已通过 SSH 以 `deploy` 登录并验证 Docker 可用；GitHub Actions 使用的私钥/host key secrets 尚未确认（见 C） |
| CD-06 | 在 GitHub 仓库配置 Actions Secrets | 未验证 | Secret 值不可读取，需仓库管理员确认配置情况 |
| CD-07 | CI 通过后合并 PR 到 `main` | 未开始 | PR #9 仍打开、未合并；核验时最新 head 的 `test` check 成功 |
| CD-08 | 检查 CD、服务器健康状态和标准 Compose 切换结果 | 阻塞 | 尚未部署；标准 Compose 校验已通过。**当前脚本仍以公网 health/OIDC 为硬判据，合并前必须先在甲/乙中选定**；服务端口仍绑定公网地址，首次部署会自动收敛；见 CD-I05、CD-I07 |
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

2026-12-03 14:54 实测：助手 `enable --now` 后 `is-active` 为 `active`，4 条 `Registered tunnel connection`（QUIC），预检全 PASS；15:22 用户以“延迟太大”要求停用，助手已 `disable --now`，现为 `disabled`/`inactive`。Tunnel 与 CD 无关，公网入口另见 [cd-deployment.md](./cd-deployment.md) §6。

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

**结论（2026-12-03 14:39，已解决）**：官方直拉已恢复，代理不再需要。以 `deploy` 身份连续执行两次官方拉取：

```bash
sudo -u deploy docker pull ghcr.io/kuiwa/triagedeck:latest
# Digest: sha256:3170e77474fe263c71148848c97d0ccbdda74e7fff7285a952fbde63f35409e5
# Status: Downloaded newer image for ghcr.io/kuiwa/triagedeck:latest
sudo -u deploy docker pull ghcr.io/kuiwa/triagedeck:latest
# Status: Image is up to date
```

两次都成功，digest 与之前代理拉取完全一致。`compose.server.yml` 与 `scripts/deploy-server.sh` **保持官方 `ghcr.io`，不做修改**。

历史记录（保留备查）：`ghcr.docker.proxy.net` 的 DNS 返回 `SERVFAIL`；`ghcr.dockerproxy.net`（无多余的点）拉取成功，manifest/config/8 个 layer digests 与官方一致；此前官方直拉曾在 240 秒内多次超时。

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

它会将 App 和 Keycloak 端口限制到 loopback、取消 Postgres 的宿主机端口发布，并为长运行容器设置重启策略。**公网入口（Cloudflare Tunnel）当前已停用，部署不依赖它**；公网可达性只作记录，见 [cd-deployment.md](./cd-deployment.md) §6。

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

- App 本机 `/actuator/health` 状态为 `UP`。
- 容器网络内 OIDC discovery 的 `issuer` 与 app 的 `KEYCLOAK_ISSUER_URI` 一致（当前预期 `https://auth.kevivian.com/realms/triagedeck`）。
- `.env` 中 App 镜像 tag 是本次合并的 commit SHA。
- Compose 状态显示长运行服务正常；`kafka-init` 是一次性任务，成功后退出是正常现象。
- App/Keycloak 仅监听 loopback，Postgres 没有宿主机发布端口。Cloudflare Tunnel 已停用，不属于验收项。
- **公网 health / OIDC 仅作记录**：入口未打通时记录 WARN，不阻断部署；注意当前脚本仍是硬判据，需先执行甲或乙（见第 1 节结论）。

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
| CD-I04 | 2026-12-03 | CD-04 | `ghcr.io/kuiwa/triagedeck:latest` 直拉 blob 曾多次超时；文档原写的 `ghcr.docker.proxy.net` DNS 为 `SERVFAIL` | 已解决 | 14:39 以 `deploy` 重试官方直拉成功并复测一次，确认网络已恢复；保持官方 `ghcr.io`，不改镜像源 | `docker pull ghcr.io/kuiwa/triagedeck:latest` → `Downloaded newer image`，digest `sha256:3170e774…09e5`；第二次 → `Image is up to date`；digest 与代理拉取一致；未重启服务 |
| CD-I05 | 2026-12-03 | CD-02、CD-08 | 腾讯云按 SNI 拦截未备案域名：域名 SNI 到 443 被 reset（境内/境外均如此），境外 HTTP 被 302 到 `dnspod.qcloud.com/static/webblock.html`；导致 Let's Encrypt HTTP-01 与公网 health/OIDC 检查失败 | 阻塞 | 待用户从 B1（非标端口 8443）/B2（ICP 备案）/B3（香港反代）/B4（暂不处理）中选定；Tunnel 因延迟已被要求停用 | `curl -k https://1.15.146.245/` → 200（SNI=IP）；`curl https://app.kevivian.com/` → reset；check-host.net 境外节点 HTTP 302 / HTTPS reset；境内 Mac 同样 reset；`http://1.15.146.245:8080/actuator/health` → 200；`127.0.0.1:8443` 本机 `tls8443-ok`，外部超时（安全组未放行） |
| CD-I06 | 2026-12-03 | CD-02、CD-08 | `cloudflared-triagedeck.service` 原为 disabled/inactive | 已解决（按用户要求停用） | 14:54 启用验证（4 条 QUIC、预检全 PASS）；15:22 用户以“延迟太大”要求停用，已 `systemctl disable --now`，现为 `disabled`/`inactive` | `systemctl is-enabled` → disabled；`is-active` → inactive；未读取 token |
| CD-I07 | 2026-12-03 | CD-02、CD-08 | 仍运行调试 Compose：App/Keycloak 绑定 `0.0.0.0:8080/8081`，UFW 也对 Anywhere 放行 8080/8081；云防火墙状态未知 | 阻塞 | 服务器本地备份已完成，Mac 副本已校验；剩余异地加密上传（A）。确认维护窗口后合并 PR #9，由 CD 切到标准 `compose.server.yml`，验证仅 loopback 绑定并确认云防火墙关闭服务端口 | `docker ps` 显示公网绑定；`ufw status` 显示 8080/8081 Anywhere 放行；标准 Compose 本地与服务器 `config --quiet` 均通过 |

## 12. 完成记录

| 项目 | 记录 |
|---|---|
| 首次成功部署时间 | 尚未部署 |
| 部署 commit SHA | 尚未部署 |
| GitHub Actions CD run | 尚未触发；PR #9 的 CI `test` 对 `cf865fb` 成功；PR head 现为 `b421201` |
| App 本机 health | `UP`，2026-12-03 14:38（`curl http://127.0.0.1:8080/actuator/health`，db/redis/diskSpace/ping 均 UP） |
| App 公网 health | 域名 HTTPS 被 SNI 拦截（境内/境外 reset）；`http://1.15.146.245:8080` 可 200。公网入口待定（B1–B4） |
| OIDC issuer | 当前 `https://app.kevivian.com/realms/triagedeck`（调试 Compose）；切到标准 Compose 后应为 `https://auth.kevivian.com/realms/triagedeck` |
| 数据库备份位置（不含备份内容） | 服务器 `/home/ubuntu/triagedeck-backups`（权限 `600`）；Mac `~/triagedeck-backups/`（哈希已核对）；待加密上传异地 |
| 遗留问题/后续动作 | 用户决定甲/乙；决定 8443 测试块与 auth 站点保留/回滚；确认 Secrets 名称；确认维护窗口后合并 PR #9 |
