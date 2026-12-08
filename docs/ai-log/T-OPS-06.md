# T-OPS-06 执行记录（域名入口证书 + 登录链路合并修复）

- 本任务给模型读了什么：`AGENTS.md`、`docs/ops/reverse-proxy.md`、`docs/ops/cd-deployment.md`、
  `docs/adr/0023-nginx-ip-direct-entry.md`、`deploy/nginx/*.conf`、`scripts/install-reverse-proxy.sh`、
  `scripts/deploy-server.sh`、`docker-compose.yml`、`compose.server.yml`、`keycloak/realm-export.json`、
  `frontend/src/auth/{runtimeConfig,userManager,accessToken}.ts`、`frontend/src/landing/appLink.ts`、
  `frontend/src/App.tsx`，以及服务器现场（`nginx -T`、`certbot certificates`、live realm 的 kcadm 输出、
  两个入口的 discovery 与 `redirect_uri` 探测）。
- 一次通过还是返工几次：返工 2 次。
  1. 首版方案是「Keycloak 动态 hostname + 后端多 issuer 白名单 + realm 补端口 80 回调」，
     用户确认备案已通过后改为「域名为主、IP 只做 301」，方案整体简化；
  2. `keycloak-init` 最初按常驻一次性服务写进默认 `up`，实测 `docker compose up -d --wait`
     会把「一次性容器退出(0)」判为失败（`container ... exited (0)`），改为 `profiles: ["init"]`
     + `compose run --rm` 显式执行。
- 人工改了哪里：无人工改代码。服务器侧由模型代为执行：certbot 申请 `kevivian.com`+`www` 证书、
  安装/刷新 nginx site、kcadm 同步 `triagedeck-spa`、把 `.env` 的
  `TRIAGEDECK_APP_HOST_BIND`/`TRIAGEDECK_KEYCLOAK_HOST_BIND` 收紧为 `127.0.0.1`（已备份 `.env.bak-*`）。

## 现场事实

```text
# 修复前：只有 app 域名有 443 + 证书
nginx -T | grep 'listen 443'      → 仅 app.kevivian.com
certbot certificates              → 仅 Certificate Name: app.kevivian.com

# 修复前：live realm 缺端口 80 回调
auth?redirect_uri=http://1.15.146.245/callback      → 400 Invalid parameter: redirect_uri
auth?redirect_uri=http://1.15.146.245:8080/callback → 200

# `--import-realm` 不会更新已存在 realm（因此 realm-export.json 的端口 80 条目从未生效）
kcadm get clients/<id> --fields redirectUris → 无 http://1.15.146.245/callback
kcadm get clients/<id> --fields attributes  → {}（PKCE 与 post-logout 均未下发）
```

## 修复后实测

```text
https://kevivian.com/            → 200，<title>TriageDeck · 告警分诊台与统一审计
https://kevivian.com/assets/...  → 200 text/javascript
https://www.kevivian.com/        → 301 https://kevivian.com/
http://kevivian.com/             → 301 https://kevivian.com/
http://1.15.146.245/             → 301 https://app.kevivian.com/
http://1.15.146.245/realms/...   → 301 https://app.kevivian.com/realms/...
http://1.15.146.245:8080         → 不可达（宿主绑定已收紧为 127.0.0.1）
https://app.kevivian.com/actuator/health → {"status":"UP"}
https://app.kevivian.com/runtime-config.js → {"keycloakUrl":"https://app.kevivian.com"}
discovery issuer                 → https://app.kevivian.com/realms/triagedeck
docker compose ps                → app 127.0.0.1:8080, keycloak 127.0.0.1:8081
kcadm get clients/<id>           → attributes 含 pkce.code.challenge.method=S256 与 post.logout.redirect.uris
```

## 推送工具

本机到 `github.com` 的 HTTPS 会偶发 `Failed to connect ... after 75005 ms` / `Could not resolve host`，
因此新增 `scripts/git-push.sh`：默认 4 次尝试、5s 起指数退避（上限 60s），支持
`--force-with-lease`、`--tries`、`--delay`、`--remote`、指定分支；首次推送自动 `-u`，
已跟踪分支不再重复设置上游。实测第 1 次 DNS 失败、第 2 次成功（`Everything up-to-date`）。

## 服务器上的临时部署（分支未合并期间）

旧镜像 `4aaf0d2` 的 landing bundle 仍带 `url.port = "80"` 的 IP 特判，`https://kevivian.com`
的登录按钮会指向 `https://kevivian.com:80/`（连接失败）。为让线上立即可用，在服务器上用
「已有镜像 + 新 jar」覆盖构建了一个与分支 HEAD 同 tag 的镜像（不触发编译，服务器仅 3GB 内存）：

```text
scp app/build/libs/app-0.1.0.jar  → /tmp/td-img/app.jar
Dockerfile: FROM ghcr.dockerproxy.net/kuiwa/triagedeck:4aaf0d2...
            COPY app.jar /app/app.jar
docker build -t ghcr.dockerproxy.net/kuiwa/triagedeck:7956635...
.env: TRIAGEDECK_IMAGE_TAG=7956635...（原值备份 .env.bak-manual-*）
docker compose -f docker-compose.yml -f compose.server.yml up -d --wait app
```

验证：

```text
https://kevivian.com/assets/landing-VgREKQnF.js  → 无 port="80"（旧 bundle 有）
https://app.kevivian.com/assets/main-zdRJXIVA.js → 无 port="80"
admin-cli password grant token → iss=https://app.kevivian.com/realms/triagedeck
/api/whoami 带该 token → 403 ACCESS_DENIED（admin-cli token 无 realm_access，非回归；
                                401 才代表 issuer/签名不匹配）
```

合并到 `main` 后 CD 会把 `.env` 的 `TRIAGEDECK_IMAGE_TAG` 改写为合并 commit 并部署真正的
`ghcr.io` 镜像；上面这个本地 tag 变成未引用镜像，可在服务器上 `docker image rm` 清理。

## 未完成（需要用户执行）

分支 `bugfix_12081947_domain_access` 已推送，但仓库要经 PR 合并到 `main` 才会触发 CD 发布正式镜像。

## 2026-12-08 CD 首次发布失败（PR #49 合并后）

现象：`Run set -euo pipefail` → `install: cannot create regular file
'/opt/triagedeck/keycloak/triagedeck-spa-client.patch.json': Permission denied`。

根因：`/opt/triagedeck` 属组是 `deploy` 且 `2775`，但 `keycloak/` 是别人 `git clone`
留下的 `ubuntu:ubuntu 755`，部署用户 `deploy` 无法写入该子目录；失败发生在两个 Compose
文件已被替换之后，因此目录处于半更新状态（容器仍是旧版本，重跑即可收敛）。

处理：

- 服务器：`sudo chown ubuntu:deploy /opt/triagedeck/keycloak && sudo chmod 2775 /opt/triagedeck/keycloak`，
  用 `sudo -u deploy test -w` 验证通过。
- 代码：`scripts/deploy-server.sh` 新增 `require_writable_target()`，在任何写入之前校验
  compose 文件、`.env`、client patch 的目录与文件可写性，失败时打印修复命令后退出。
- 文档：`docs/ops/cd-deployment.md` 启动前确认清单 + 变更记录，`docs/adr/0024` 补记。
