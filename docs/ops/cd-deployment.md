# CD 自动部署（当前实现与执行清单）

> 范围：**只覆盖 GitHub Actions 对服务器的自动部署**。公网访问（域名未备案被腾讯云按 SNI 拦截）与本流程无关，另行处理，见 §6。
> 本文替代 `docs/ops/github-cd-deployment-checklist.md`（旧文档已停用，仅留作历史记录）。
> 更新时间：2026-12-03。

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
2. 把三份 Compose 文件安装到 `/opt/triagedeck`；
3. 校验 `.env`、`keycloak/realm-export.json` 存在，且 `TRIAGEDECK_IMAGE_TAG` 恰好一行；
4. 用 `docker compose config --quiet` 校验配置；
5. 记录当前 app 容器镜像并打 `:rollback` 标签（回滚快照）；
6. 把 `.env` 的 tag 改为本次 SHA；
7. `compose pull app` → `compose up -d --wait`（postgres/keycloak/kafka/redis/app）→ `compose run --rm kafka-init`；
8. **健康判据（方案甲）**：
   - 硬判据：`http://127.0.0.1:8080/actuator/health` 返回 `UP`；
   - 硬判据：容器网络内读取 Keycloak discovery，`issuer` 必须等于 app 的 `KEYCLOAK_ISSUER_URI`（由 `docker compose config --format json` 读取）；
   - 公网 `https://app.kevivian.com/actuator/health` 与 `https://auth.kevivian.com/...` **只打印日志**，失败不阻断、不触发回滚；
9. 任一步失败 → tag 改回 `rollback` → `compose up -d --wait` → 再次校验本地健康。**数据库与 Flyway schema 不会回滚。**

## 2. 当前状态（逐项）

| ID | 项目 | 状态 | 说明 |
|---|---|---|---|
| CD-1 | 工作流 `.github/workflows/cd.yml` | 已完成 | `main` 的 CI 成功后触发；`publish` + `deploy`；跳过旧于 main HEAD 的 CI 结果。PR #9 head `942e421`，`test` 成功 |
| CD-2 | 部署脚本 `scripts/deploy-server.sh` | 已完成 | 快照 / 切换 tag / 拉取 / 等待健康 / 失败回滚 |
| CD-3 | 健康判据改为本地校验（方案甲） | 已完成 | 提交 `942e421`；公网检查降级为日志 |
| CD-4 | 服务器前置条件 | 已完成 | `deploy` 有 Docker 权限；`/opt/triagedeck` 可写；`.env` 有 1 条 tag；标准 Compose 校验通过 |
| CD-5 | 服务器拉取 GHCR | 已完成 | 以 `deploy` 直拉成功，digest 与官方一致；继续用 `ghcr.io`，不改代理 |
| CD-6 | GitHub Actions Secrets 名称 | **待你确认** | 见 §3.1 |
| CD-7 | 合并 PR #9 | **待你执行** | 见 §3.2；合并即首轮部署 |
| CD-8 | 首轮部署验证 | 未开始 | 合并后由助手执行 §4 |
| CD-9 | 回滚演练（可选） | 未开始 | 需要一次可控的失败注入，建议稳定后再做 |
| CD-10 | 公网入口 | 非阻塞 | 腾讯云未备案 SNI 拦截，另行处理，见 §6 |

## 3. 必须由你做的事

### 3.1 确认 4 个 Actions Secrets 名称（必须）

GitHub 仓库 → **Settings → Secrets and variables → Actions → Repository secrets**，确认以下名称存在：

- `DEPLOY_HOST`
- `DEPLOY_USER`
- `DEPLOY_SSH_PRIVATE_KEY`
- `DEPLOY_KNOWN_HOSTS`

`DEPLOY_PORT` 可选（默认 `22`）。**只回答名称是否存在，不要发送任何值。**

### 3.2 确认维护窗口并合并 PR #9（必须）

合并即触发首轮 CD，影响如下：

- 构建并推送本次合并 SHA 的镜像；
- 服务器切换到标准 Compose：app/keycloak 只监听 loopback，postgres/kafka/redis 不再发布宿主端口；
- app 重启，预计中断 1–2 分钟；
- OIDC issuer 从 `https://app.kevivian.com/realms/triagedeck` 切到 `https://auth.kevivian.com/realms/triagedeck`。

失败时脚本自动回滚 app 镜像（数据库不回滚）。

需要你：告诉我一个可合并的时间，并在 GitHub 点 **Merge**；或明确授权我合并。

> 若你要求首轮**不切换 issuer**，请在合并前说一声；当前默认按仓库内的标准 Compose 组合部署。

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
