# CD 自动部署（当前实现与执行清单）

> 范围：覆盖 **Gitee Go 日常自动部署 + GitHub Actions 手动备用部署**，以及部署后浏览器可用的公网入口。
> 公网入口现在是 `https://app.kevivian.com`（nginx 统一反代），见 §0.1 与
> [`reverse-proxy.md`](./reverse-proxy.md)。
> 本文替代 `docs/ops/github-cd-deployment-checklist.md`（旧文档已停用，仅留作历史记录）。
> 更新时间：2026-12-16。

## 0.0 2026-12-16 国内托管迁移（ADR-0072）

- **日常发布**：推 Gitee `main` → Gitee Go `.workflow/MasterPipeline.yml` → 测试 → 构建镜像并推送腾讯云 TCR → `triagedeck-deploy` / `deploy-server.sh`。
- **备用发布**：GitHub Actions `.github/workflows/cd.yml` 在 CI 于 `main` push 成功后自动触发（也可 `workflow_dispatch` 手动触发），构建并推送 GHCR，随后 SSH 调用 `deploy-server.sh`（ADR-0084；Gitee Go 主链路仍推 TCR）。
- **代码同步**：`.github/workflows/sync-from-gitee.yml` 定时/手动把 Gitee `main` 内容同步到 GitHub `main`：生成同步提交 → 分支 + PR → dispatch `ci.yml` 等 `test` 通过 → squash merge；合并产生的 main push 自动触发 CI，CI 成功后 `cd.yml` 通过 `workflow_run` 自动部署，不再手动 dispatch CD（ADR-0083）。
- **镜像仓库**：Gitee Go 主链路推腾讯云 TCR；GitHub 备用 CD 推 GHCR（`ghcr.io/<owner>/triagedeck`），服务器 `.env` 设为 `TRIAGEDECK_IMAGE_REPOSITORY=ghcr.dockerproxy.net/kuiwa/triagedeck`（由共享 `deploy-server.sh` 用 `TRIAGEDECK_CANONICAL_REGISTRY=ghcr.io` 校验 digest，ADR-0084）。共享文件 `compose.server.yml`/`deploy-server.sh`/`ci.yml` 保持 Gitee 兼容不改。
- **环境变量**：`TRIAGEDECK_CANONICAL_REGISTRY` 可选，仅在使用第三方 GHCR 代理时设为 `ghcr.io`；TCR 直连留空。
- 完整方案、Gitee Go/TCR 前置步骤与额度切换流程见 [`git-hosting-failover.md`](./git-hosting-failover.md)。
- 以下 §0.1 之后的 GHCR 代理、旧 CD-5/CD-14 记录为 2026-12-03 历史实现；新部署以本节与 `git-hosting-failover.md` 为准。

## 0.1 公网入口（2026-12-03 起，2026-12-07 增加官网）

| 项 | 值 |
|---|---|
| 控制台入口 | `https://app.kevivian.com`（Let's Encrypt 证书，nginx 终结 TLS） |
| 官网首页 | 目标地址 `https://kevivian.com`（同一 app 镜像的 `/landing/index.html`，`www` 301 到根域）。**备案未完成前不可用**：apex 不在备案网站域名内，会被 302 到 dnspod webblock；临时预览用 `http://1.15.146.245:8080/landing/`，见 [`reverse-proxy.md`](./reverse-proxy.md) §6.1 |
| Keycloak issuer | `https://app.kevivian.com/realms/triagedeck`（同源 `/realms/` 反代） |
| `.env` 必备 | `KEYCLOAK_PUBLIC_URL=https://app.kevivian.com` |
| nginx 配置 | 仓库 [`deploy/nginx/triagedeck.conf`](../../deploy/nginx/triagedeck.conf) + [`triagedeck-landing.conf`](../../deploy/nginx/triagedeck-landing.conf)，安装脚本 [`scripts/install-reverse-proxy.sh`](../../scripts/install-reverse-proxy.sh) |
| 文档 | [`reverse-proxy.md`](./reverse-proxy.md) |

> 早期文档里的「域名被云厂商 SNI 拦截、只能 IP 明文」只对**未备案域名**成立：备案覆盖的是
> `app.kevivian.com`，它从 2026-12-03 23:40 起实测 200；apex `kevivian.com` 尚未在备案内，
> 仍被 302 到 webblock（2026-12-07 复测），见 [`reverse-proxy.md`](./reverse-proxy.md) §6.1。
> IP 明文（`http://1.15.146.245:8080`）仍是备案完成前的应急入口，见 §6。

## 0. 只有两个 Compose 文件，用哪个一目了然

| 文件 | 用在哪 | 命令 |
|---|---|---|
| `docker-compose.yml` | **手工启动**：本机开发 / 调试，也可在服务器上临时手工起栈 | `docker compose up -d` |
| `compose.server.yml` | **服务器部署（GitHub CD 与手工运维都只用它）** | `docker compose -f compose.server.yml up -d` |

- `compose.server.yml` 用 `include:` 引用 `docker-compose.yml`，只覆盖「服务器与本地不同」的部分：镜像来源、`restart: unless-stopped`、端口绑定、公网地址。服务定义 / 依赖 / 健康检查在仓库里只有 `docker-compose.yml` 一份，不会两边漂移。
- CD 把这两个文件一起下发到 `/opt/triagedeck`；在服务器上手工操作时只需记住 `-f compose.server.yml`。
- 两个文件都**没有 `profiles`**：`up -d` 会把 postgres / keycloak / kafka / kafka-init / redis / app 全部拉起。少起 kafka 会让 app 启动就退出，少起 redis 会让 `/actuator/health` 变 503。
- 浏览器看到的 Keycloak 地址：`KC_HOSTNAME` 与 app 的 `KEYCLOAK_ISSUER_URI` 都从同一个值派生，两者不一致就是登录后 401 循环。本机不设 `KEYCLOAK_PUBLIC_URL` 时默认 `http://localhost:${KEYCLOAK_HOST_PORT:-8081}`（改端口自动跟随）；服务器上由 `KEYCLOAK_PUBLIC_URL` 决定，`compose.server.yml` 用 `:?` 强制必填。
- Casbin 默认使用 jar 内策略；启用外部热加载时，`.env` 需设置 `CASBIN_POLICY_HOST_DIR`（宿主目录，含 `model.conf` / `policy.csv`）及 `CASBIN_POLICY_DIR=/etc/triagedeck/casbin`。修改外部 `policy.csv` 后调用 admin reload 接口，不必重启容器。

常用命令：

```bash
# 本机（仓库根目录，先 cp .env.example .env）
# 本地编译 + 启动：镜像由本仓库 Dockerfile 构建，不依赖任何服务器变量
docker compose up -d --build         # 构建 app 镜像并起全栈
docker compose ps
docker compose logs -f app
./scripts/start-stack.sh             # 交互式：只起部分服务 / 是否重建 app
./gradlew :app:bootRun               # 后端跑宿主机（依赖仍由本文件提供）

# 服务器（/opt/triagedeck，.env 里已有 TRIAGEDECK_IMAGE_TAG 与 KEYCLOAK_PUBLIC_URL）
# 完整步骤（含 kafka-init 与健康判据）见 §0.3；这里只列最常用命令。
docker compose -f docker-compose.yml -f compose.server.yml ps
docker compose -f docker-compose.yml -f compose.server.yml logs -f app
```

## 0.2 Redis 告警缓存与 metrics

Compose 的缓存开关与 `APP_ALERT_INGRESS_MODE`（Kafka/Redis 摄入模式）相互独立。缓存默认关闭；按 [ADR-0015](../adr/0015-redis-alert-read-cache.md) 完成共享 Redis 容量、淘汰及故障验证后，才在服务器 `/opt/triagedeck/.env` 中显式设置：

```dotenv
APP_ALERT_CACHE_ENABLED=true
```

Metrics 默认不通过 HTTP 暴露。需要查询时，在同一 `.env` 中配置：

```dotenv
MANAGEMENT_ENDPOINTS_WEB_EXPOSURE_INCLUDE=health,info,metrics
```

2026-12-04，运维方明确授权当前服务器在真实 Redis/负载验证完成前临时开启缓存。服务器 `.env` 已设置缓存与 metrics 开关；在包含本节 Compose 映射和 admin-only 安全规则的提交经 `main` CD 部署前，运行中的 app 尚不会读取这些设置。此例外不替代 ADR 中要求的后续 Redis 容量、淘汰及故障验证。

重建 app 使环境变量生效：

```bash
cd /opt/triagedeck
docker compose -f compose.server.yml up -d app
```

`/actuator/metrics` 和所有子路径仅允许带 admin JWT 的请求；匿名请求返回 401，非 admin 返回 403。不要把 access token 写入 `.env`、命令历史或日志。查询活动列表缓存命中次数：

```bash
curl -fsS \
  -H "Authorization: Bearer ${ADMIN_ACCESS_TOKEN:?set via an approved secure method}" \
  'http://127.0.0.1:8080/actuator/metrics/triagedeck.alert.cache?tag=cache.type:active_list&tag=cache.result:hit'
```

响应 `measurements` 中的 `COUNT` 是匹配该 `cache.type` / `cache.result` 的观测次数。将 `cache.result:hit` 改为 `cache.result:miss` 可查询未命中；`cache.type:active_detail` 可查看活动详情。若缓存开关关闭，读请求会记录 `bypass`，不会产生缓存命中。

## 0.3 服务器手动启动（与 CD 同一条命令）

服务器上不要用 `docker compose up -d --build`：服务器没有源码构建步骤，`compose.server.yml`
已把 app 固定为 TCR 已发布镜像（`build: !reset null`）。手动启动与 `scripts/deploy-server.sh`
第 8 步使用同一组命令：

```bash
cd /opt/triagedeck

# 1) 启动并等待健康（显式两份文件，与 deploy-server.sh 完全一致）
docker compose -f docker-compose.yml -f compose.server.yml \
  up -d --wait --wait-timeout 420 postgres keycloak kafka redis app

# 2) 建 topic（幂等的一次性任务；新数据卷首次启动必须执行）
docker compose -f docker-compose.yml -f compose.server.yml \
  run --rm kafka-init

# 3) 判据：本机 health 为 UP
curl -fsS http://127.0.0.1:8080/actuator/health
```

`compose.server.yml` 用 `include:` 引用了 `docker-compose.yml`，因此
`docker compose -f compose.server.yml up -d` 与上面的双文件写法等价；需要逐字对齐 CD 时用双文件写法。

启动前确认：

- 以专用非 root 部署用户（Docker 组）执行，不要用 `sudo`；
- `/opt/triagedeck/.env` 存在，且恰有一行 `TRIAGEDECK_IMAGE_TAG=<40 位 commit SHA>` 与
  `KEYCLOAK_PUBLIC_URL=https://app.kevivian.com`；
- `/opt/triagedeck/keycloak/realm-export.json` 存在；
- `/opt/triagedeck` 与 `/opt/triagedeck/keycloak/` 必须**对部署用户可写**（目录模式 `2775`，
  属组为部署用户所在组）。CD 每次都要覆盖 `docker-compose.yml`、`compose.server.yml`、
  `keycloak/triagedeck-spa-client.patch.json`、`keycloak/triagedeck-guest-client.patch.json`
  与 `.env`。

  只有**目录**权限是硬要求：脚本用「同目录临时文件 + `mv`」原子替换，目标文件本身不可写
  （早前由 `ubuntu` 等其他用户创建）也能正常覆盖，不再需要 `sudo chown` 单个文件。
  脚本会在替换时打印 `Replacing … via atomic rename` 提示，说明该文件所有者不是部署用户。
  `.env` 同样通过临时文件重写（保持 `600`），因此也不要求文件本身可写。

  一次性设置目录（部署目录若是别人 `git clone` 出来的，属主 `ubuntu:ubuntu`、`755`）：

  ```bash
  sudo chown ubuntu:deploy /opt/triagedeck /opt/triagedeck/keycloak
  sudo chmod 2775 /opt/triagedeck /opt/triagedeck/keycloak   # setgid：新文件自动继承 deploy 组
  ```

  `deploy-server.sh` 会在**任何写入之前**预检目录可写性；只有目录不可写时才打印修复命令并退出。
  已存在的 Compose / Keycloak 文件必须可读，否则给出 `sudo chmod 644 <file>` 的修复提示；
- `.env` 中 `POSTGRES_PASSWORD`、`KEYCLOAK_ADMIN_PASSWORD`、`KC_DEMO_*_PASSWORD`、
  `KC_COLLECTOR_SECRET` 均已填写。缺任何一个，Compose 会在解析阶段直接报缺少必填变量。
  `KC_DEMO_GUEST_PASSWORD` 缺省为 `change-me-guest`：它是**故意公开**的只读演示凭据，
  经 `/runtime-config.js` 下发给官网「游客登录」；请确认 guest 账号只保留 viewer 角色
  （`alert:read` / `audit:read` / `audit:read_masked` / `ai:*` / `whoami:read`），
  不要给它 `alert:clear`、`weather:configure` 或 `audit:export`。需要关闭入口时在 `.env`
  设 `GUEST_ENABLED=false`。
- 天气规则：仓库只提供镜像内默认配置，**不由 CD 下发**。`deploy-server.sh` 会创建服务器配置目录
  `/opt/triagedeck/weather/` 并把 `.env` 的 `WEATHER_RULES_HOST_DIR` 指向它；目录里没有
  `weather-alert-rules.json` 时，应用启动会用默认配置生成一份。已有文件一律沿用，不覆盖。
  不要把该变量指向仓库路径（如 `./alert/src/...`）：服务器工作树不跟随 `main`，而且服务器配置
  不应放进仓库目录（AGENTS.md §10、ADR-0020）。
- 天气城市坐标：默认内置成都（`30.5728,104.0668`）与北京（`39.9042,116.4074`），可用
  `WEATHER_COORDINATES_CHENGDU` / `WEATHER_COORDINATES_BEIJING` 覆盖。新增城市直接在
  `POST /api/weather/locations` 带 `latitude`/`longitude` 注册；不带坐标又不在内置表里的城市
  采集会失败，并在 `POST /api/weather/collect` 的 `failures` 中报告原因。

常用观察命令：

```bash
cd /opt/triagedeck
docker compose -f docker-compose.yml -f compose.server.yml ps
docker compose -f docker-compose.yml -f compose.server.yml logs -f app
docker compose -f docker-compose.yml -f compose.server.yml logs --tail=100 kafka-init
```

判据补充：

- `postgres`、`keycloak`、`kafka`、`redis`、`app` 应为 running/healthy；
  `kafka-init` 与 `keycloak-init` 成功退出（`exited 0`）是正常状态，它们不是常驻服务。
- `keycloak-init` 用 kcadm 把 `keycloak/triagedeck-spa-client.patch.json` 覆盖到 live realm 的
  `triagedeck-spa`，并幂等创建/更新 `triagedeck-guest` 客户端与 `guest` 账号（只授 viewer）：
  `start-dev --import-realm` 只在 realm 不存在时导入，改了 `realm-export.json`
  并不会更新已有 realm（客户端回调/属性会静默落后）。手工补跑：
  `TD_COMPOSE=server ./scripts/sync-keycloak-client.sh`。
- 8080 / 8081 默认只绑定 `127.0.0.1`（`TRIAGEDECK_APP_HOST_BIND` / `TRIAGEDECK_KEYCLOAK_HOST_BIND`，
  见 ADR-0024），公网只经 nginx 的 80/443。`deploy-server.sh` 现在会**直接拒绝**
  `0.0.0.0` / `::`：容器端口不再允许绕过 nginx 暴露（ADR-0030）。排障用 SSH 隧道：
  `ssh -L 8081:127.0.0.1:8081 <user>@<server>`。
- `/admin/`（Keycloak 管理后台）由 nginx 访问控制保护，默认 `deny all`，
  运维按 [`reverse-proxy.md`](./reverse-proxy.md) §2.2 生成 htpasswd 后用
  `install-reverse-proxy.sh --admin-basic-auth` 开启。它不属于 CD 下发内容（只改宿主机 nginx）。
- Keycloak discovery 的 `issuer` 必须等于 app 的 `KEYCLOAK_ISSUER_URI`；两者都由
  `.env` 的 `KEYCLOAK_PUBLIC_URL` 派生，不一致会导致登录后 401 循环。可在服务器核对：

```bash
cd /opt/triagedeck
endpoint="$(docker compose -f docker-compose.yml -f compose.server.yml port keycloak 8080 | head -n1)"
curl -fsS "http://$endpoint/realms/triagedeck/.well-known/openid-configuration" \
  | python3 -c 'import json,sys; print(json.load(sys.stdin)["issuer"])'
grep -E '^KEYCLOAK_PUBLIC_URL=' .env
# 公网入口（域名，证书由 nginx 终结）
curl -fsS https://app.kevivian.com/realms/triagedeck/.well-known/openid-configuration \
  | python3 -c 'import json,sys; print(json.load(sys.stdin)["issuer"])'
```

这一命令只启动 `.env` 中**当前**的镜像 tag，不会发布新版本，也没有 CD 的部署前快照与
自动回滚。发新版本请走 `main` 的 CI/CD；确需手动换版本时按下面「指定 app 版本」操作。

### 0.4 Keycloak 版本升级与数据库备份（ADR-0030）

`keycloak` 镜像从 `26.0` 升到 `26.8.2` 时，Keycloak 会在启动时执行**不可逆**的
DB schema 迁移。CD 的自动回滚只恢复镜像与 Compose 文件，**不会回滚数据库**，
因此 `deploy-server.sh` 在 `compose up` 之前自动做一次逻辑备份：

```bash
# 位置（只留在服务器，.gitignore 已忽略）
/opt/triagedeck/backups/keycloak-<UTC 时间戳>.dump   # pg_dump -Fc，保留最近 10 份
```

备份失败（磁盘满、postgres 未起等）只打印 `WARN` 并继续部署，属已知取舍：
升级窗口内仍有前一份备份可用。首次升级前建议手工再打一份兜底。

升级后若 `keycloak` 一直 unhealthy、自动回滚也起不来（旧镜像读新 schema 会失败），
按下面顺序恢复，**不要**在恢复数据库前反复 `up -d`：

```bash
cd /opt/triagedeck
ls -1t backups/keycloak-*.dump | head -n1        # 找到升级前的备份
docker compose -f compose.server.yml stop keycloak
docker compose -f compose.server.yml exec -T postgres psql -U triagedeck -d postgres   -c 'DROP DATABASE IF EXISTS keycloak;' -c 'CREATE DATABASE keycloak OWNER triagedeck;'
docker compose -f compose.server.yml exec -T postgres   pg_restore -U triagedeck -d keycloak --no-owner --clean --if-exists   < backups/keycloak-<ts>.dump
# 再把 docker-compose.yml 的 keycloak image 临时改回 quay.io/keycloak/keycloak:26.0 并重启
```

升级后核对（任一失败都按上面回滚）：

```bash
cd /opt/triagedeck
docker compose -f compose.server.yml images keycloak     # 期望 26.8.2
curl -fsS https://app.kevivian.com/realms/triagedeck/.well-known/openid-configuration   | python3 -c 'import json,sys; print(json.load(sys.stdin)["issuer"])'
curl -sI https://app.kevivian.com/admin/ | head -n1      # 期望 401（Basic Auth）或 403（deny）
```

### 指定 app 版本

app 版本只由 `/opt/triagedeck/.env` 的两个变量决定，`compose.server.yml` 拼成
`image: <TRIAGEDECK_IMAGE_REPOSITORY>:<TRIAGEDECK_IMAGE_TAG>`：

```dotenv
# 当前为 GitHub CD 通道：从 GHCR 代理拉取；恢复 Gitee Go 主链路时改回 TCR 仓库
TRIAGEDECK_IMAGE_REPOSITORY=ghcr.dockerproxy.net/kuiwa/triagedeck
# 必填，镜像 tag。CD 每次部署自动改写为当次 main 的 40 位 commit SHA
TRIAGEDECK_IMAGE_TAG=4c2372e5d5402a90e63d526bc515d34eac580ec4
# 可选，代理镜像的可信源，默认 ghcr.io
TRIAGEDECK_CANONICAL_REGISTRY=ghcr.io
```

手动切换版本：

```bash
cd /opt/triagedeck
tag=COMMIT_SHA_HERE
repo="$(sed -n 's/^TRIAGEDECK_IMAGE_REPOSITORY=//p' .env)"
: "${repo:?set TRIAGEDECK_IMAGE_REPOSITORY in .env}"
sed -i "s/^TRIAGEDECK_IMAGE_TAG=.*/TRIAGEDECK_IMAGE_TAG=$tag/" .env
docker pull "$repo:$tag"
docker compose -f docker-compose.yml -f compose.server.yml up -d --wait --wait-timeout 420 app
```

- `TRIAGEDECK_IMAGE_TAG` 以 40 位提交 SHA 为准；`latest` 只适合临时试跑，不能作为回滚依据。
- 查看当前运行的版本：

  ```bash
  cd /opt/triagedeck
  docker compose -f docker-compose.yml -f compose.server.yml ps -q app \
    | xargs -r docker inspect --format '{{.Config.Image}}'
  ```

- 自动部署（`deploy-server.sh`）会校验 tag 必须是 40 位 SHA，且部署前把当前镜像打成 `:rollback`。
- 只改 `.env` 不会影响已运行容器，必须 `up -d` 重建 app；Keycloak 等其它服务无需重启。
- 镜像回滚不会回滚 Flyway 迁移与数据；跨版本降级前先确认 schema 兼容并有备份。

### 用 CD 脚本部署指定 SHA（手工触发）

CD 的部署动作全在 `scripts/deploy-server.sh` 中：快照当前 app 容器 → 改写 `.env` 的 tag →
拉镜像 → `up -d --wait` → `run --rm kafka-init` → 校验 health 与 OIDC issuer → 失败自动回滚。
手工部署就是把「上传文件」「执行脚本」这两步自己做一遍，以
`397831e21c175951353a35421f530dfd675e218f` 为例。

**文件必须取自同一个提交。** CD 下发的 `docker-compose.yml`、`compose.server.yml`、
`deploy-server.sh` 与 `weather-alert-rules.json` 都来自被测提交；用当前工作区文件去部署旧镜像
会让编排与镜像版本不一致。

#### 路径 A：从本机推送到服务器

```bash
cd /path/to/TriageDeck
tag=397831e21c175951353a35421f530dfd675e218f
stage="/tmp/triagedeck-deploy-$tag"   # 目录名是脚本的硬校验，不能改

# 1) 按 CD 的方式，从该提交取出四件套（摊平到 stage 根目录）
rm -rf "$stage" && mkdir -p "$stage"
git archive "$tag" docker-compose.yml compose.server.yml scripts/deploy-server.sh \
  alert/src/main/resources/weather-alert-rules.json | tar -x -C "$stage"
mv "$stage/scripts/deploy-server.sh" "$stage/"
mv "$stage/alert/src/main/resources/weather-alert-rules.json" "$stage/"
rm -rf "$stage/scripts" "$stage/alert"

# 2) 传到服务器同名目录（deploy 为专用部署用户，HOST 换成实际地址）
ssh -p "${DEPLOY_PORT:-22}" deploy@HOST "mkdir -m 700 -p '$stage'"
scp -P "${DEPLOY_PORT:-22}" \
  "$stage/docker-compose.yml" "$stage/compose.server.yml" "$stage/deploy-server.sh" \
  "$stage/weather-alert-rules.json" \
  "deploy@HOST:$stage/"

# 3) 执行；脚本自己 cd /opt/triagedeck，结束时删除 stage 文件
ssh -p "${DEPLOY_PORT:-22}" deploy@HOST "bash '$stage/deploy-server.sh' '$tag' '$stage'"
```

#### 路径 B：直接在服务器上执行

前提：`/opt/triagedeck` 是仓库 clone，且该提交已在本地对象库中。

```bash
cd /opt/triagedeck && git fetch --all --tags
tag=397831e21c175951353a35421f530dfd675e218f
stage="/tmp/triagedeck-deploy-$tag"
rm -rf "$stage" && mkdir -m 700 -p "$stage"
git archive "$tag" docker-compose.yml compose.server.yml scripts/deploy-server.sh \
  alert/src/main/resources/weather-alert-rules.json | tar -x -C "$stage"
mv "$stage/scripts/deploy-server.sh" "$stage/"
mv "$stage/alert/src/main/resources/weather-alert-rules.json" "$stage/"
rm -rf "$stage/scripts" "$stage/alert"
bash "$stage/deploy-server.sh" "$tag" "$stage"
```

#### 前置检查（不满足脚本会直接退出）

```bash
cd /opt/triagedeck
id -un                                                   # 必须是 deploy 等非 root 用户
grep -c '^TRIAGEDECK_IMAGE_TAG=' .env                    # 必须为 1
test -f keycloak/realm-export.json && echo realm-ok
docker compose -f docker-compose.yml -f compose.server.yml config --quiet && echo compose-ok
docker compose -f docker-compose.yml -f compose.server.yml ps -q app   # 必须有输出
docker pull ghcr.dockerproxy.net/kuiwa/triagedeck:397831e21c175951353a35421f530dfd675e218f
```

- `ps -q app` 无输出说明当前没有运行中的 app，脚本会以
  「An existing app container is required so a failed deployment can be rolled back.」退出；
  先按 §0.3 起栈再执行部署脚本。
- 脚本只在本地没有该 tag 时才拉取；仅当配置了 `TRIAGEDECK_CANONICAL_REGISTRY`（如 GHCR 代理设为 `ghcr.io`）时才会与可信源比对 manifest digest，取不到只告警、不阻断；TCR 直连时不做该项校验。

#### 成功判据

脚本最后一行输出：

```text
Deployed image ghcr.dockerproxy.net/kuiwa/triagedeck:397831e21c…; local health and in-cluster OIDC issuer checks passed.
```

随后复核：

```bash
cd /opt/triagedeck
grep '^TRIAGEDECK_IMAGE_TAG=' .env
docker compose -f docker-compose.yml -f compose.server.yml ps
curl -fsS http://127.0.0.1:8080/actuator/health
```

注意：脚本会把该提交的两份 Compose 文件安装到 `/opt/triagedeck`，下次 CD 部署新版本会再覆盖回来；
部署旧提交会连同旧编排配置一起生效，且不回滚 Flyway 迁移与数据。

## 1. 部署链路

```text
[日常] push / merge to Gitee main
  → Gitee Go .workflow/MasterPipeline.yml
      → 测试（JDK 21，./gradlew test --no-daemon）
      → build@docker：Dockerfile 构建前端并打入应用镜像，推送 TCR/<namespace>/triagedeck:<commit-sha>
      → shell@agent（服务器主机组）：暂存文件到 /tmp/triagedeck-deploy-<sha>
          → triagedeck-deploy <sha> <stage_dir>（flock + 权威 SHA + 当前 tag 仲裁）
          → deploy-server.sh <sha> <stage_dir>

[备用] Gitee Go 额度耗尽时 GitHub Actions 手动触发 workflow_dispatch
  → test（复用 ci.yml）
  → publish：构建并推送同一个 TCR 仓库
  → deploy ：Actions runner 通过 SSH 上传文件并执行 triagedeck-deploy <sha> <stage_dir>

[代码同步] GitHub Actions sync-from-gitee（cron 30 分钟 + 手动）
  → fetch Gitee main → 在 GitHub main 上生成同步提交 → 分支 + PR
  → dispatch CI 等 test 通过 → squash merge（main push 自动触发 CI → CD workflow_run）
```

PR（目标为 `main`）仍运行现有 Compose 校验和后端测试，但跳过前端构建；任何 push 到 `main`（包括 PR 合并和直接 push）都会在 CI 中运行 `npm ci` 和 `npm run build`。发布镜像构建时也会从同一提交的 `frontend/` 源码重新生成前端静态资源并打入 Boot JAR；构建产物不需要提交到仓库。

`deploy-server.sh` 的动作顺序：

1. 校验 tag 是 40 位 SHA、stage 目录合法、非 root 执行；
2. **部署前快照**：备份两份 Compose 文件到 `/opt/triagedeck/.deploy-backup/`，记录当前 app 容器实际使用的 Compose 文件列表，并把当前镜像打成 `:rollback`；
3. 把两份 Compose 文件安装到 `/opt/triagedeck`；
4. 校验 `.env`、`keycloak/realm-export.json` 存在，且 `TRIAGEDECK_IMAGE_TAG` 恰好一行；
5. 天气规则：创建服务器配置目录 `/opt/triagedeck/weather/`，把旧的单文件布局（`.env` 的 `WEATHER_RULES_HOST_FILE` 或部署目录根部同名文件）迁移进来，并确保 `.env` 有 `WEATHER_RULES_HOST_DIR`。**不下发规则文件**：目录为空时由应用用默认配置生成。该目录存在但不是目录、或规则文件存在但不是普通文件时直接报错退出；
6. 用 `docker compose config --quiet` 校验配置；
7. 把 `.env` 的 tag 改为本次 SHA；
8. 镜像就绪：本地已有 `<repository>:<sha>` 则跳过拉取；否则经 `compose.server.yml` 配置的镜像仓库拉取（单次 `timeout 180`，最多 4 次）。TCR 直连时跳过 digest 校验；仅当配置了 `TRIAGEDECK_CANONICAL_REGISTRY`（例如 GHCR 代理设为 `ghcr.io`）时才做跨仓库 manifest digest 校验与回退；
9. `compose up -d --wait`（postgres/keycloak/kafka/redis/app）→ `compose run --rm kafka-init`；
10. **健康判据（方案甲）**：
   - 硬判据：`http://127.0.0.1:8080/actuator/health` 返回 `UP`；
   - 硬判据：容器网络内读取 Keycloak discovery，`issuer` 必须等于 app 的 `KEYCLOAK_ISSUER_URI`（由 `docker compose config --format json` 读取）；
   - 公网 `https://app.kevivian.com/actuator/health` **只打印日志**，失败不阻断、不触发回滚；
11. 任一步失败 → **完整回滚**：还原部署前的两份 Compose 文件、按部署前实际使用的文件集合（含临时 override）重建容器，并用 `:rollback` 固定部署前镜像；随后重新计算该配置的 issuer 期望值，`compose up -d --wait` 并校验本地健康与容器内 issuer。**数据库与 Flyway schema 不会回滚。**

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
| CD-10 | 公网入口 | 已完成 | nginx 单域名 HTTPS 统一入口 `https://app.kevivian.com`；`KEYCLOAK_PUBLIC_URL` 同值；配置入库见 [`reverse-proxy.md`](./reverse-proxy.md) |
| CD-11 | Actions 访问服务器 22 端口 | 已完成 | 2026-12-03 `ufw limit 22/tcp`，境外多点实测可达 |
| CD-12 | 端口绑定 | 已完成 | `compose.server.yml`：app `${TRIAGEDECK_APP_HOST_BIND:-127.0.0.1}:8080:8080`、keycloak `${TRIAGEDECK_KEYCLOAK_HOST_BIND:-127.0.0.1}:8081:8080`；postgres/kafka/redis 不发布宿主端口。默认只留 loopback 给 nginx（ADR-0024），排障时才在 `.env` 改回 `0.0.0.0` |
| CD-14 | 镜像拉取加固 | 已完成 | 单次 `docker pull` 限时 180s、最多 4 次（挂死时逼出新连接），代理失败回退直连 `ghcr.io`。run 47127002381（merge `4c2372e5`）deploy 97s 全绿 |
| CD-13 | Compose 文件收敛为两个 | 已完成 | 删除 `docker-compose.public.yml`、`compose.debug.yml`；`compose.server.yml` 用 `include:` 引用 `docker-compose.yml` 并只覆盖服务器差异；公网地址统一走 `KEYCLOAK_PUBLIC_URL`；两个文件都去掉 profiles（`up -d` = 全栈）。用法见 §0 |
| CD-15 | 国内托管迁移（Gitee Go + TCR + GitHub 备用） | 仓库侧已完成，云端待配置 | ADR-0072：Gitee Go 自动发布、GitHub `cd.yml` 手动备用、`sync-from-gitee` 同步、`triagedeck-deploy` 仲裁；详见 [`git-hosting-failover.md`](./git-hosting-failover.md) |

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
- 本地已有该 tag 时跳过拉取；
- 拉取按「单次 180s + 最多 4 次」重试：这类挂死是 TCP 连接建立了却一个字节都不来，缩短单次时间才能逼出一条新连接；代理 4 次都不行再回退直连 `ghcr.io`（同样 4 次），成功后把镜像打回配置的仓库名。

2026-12-03 22:05 复现过一次：CD 用代理拉 `235267b0` 时连续两次各挂 7 分钟、服务器侧 `ss` 显示到 `107.175.190.198:443` 的连接 0 字节；人工 `docker pull` 重试一次后 2 分钟拉完（下载约 110MB）。同一镜像在 20:11 那次只用了 40s，说明是链路/代理节点随机挂死，不是镜像或配置问题。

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

### 2.4 两个 Compose 文件 + IP 明文的验收（2026-12-03 22:29）

CD run <https://github.com/kuiwa/TriageDeck/actions/runs/47127002381>（merge `4c2372e5`）：publish + deploy 全绿，deploy 耗时 97s。

服务器状态：

```text
TRIAGEDECK_IMAGE_TAG=4c2372e5d5402a90e63d526bc515d34eac580ec4
app       0.0.0.0:8080->8080/tcp  healthy   镜像 ghcr.dockerproxy.net/kuiwa/triagedeck:4c2372e5…
keycloak  0.0.0.0:8081->8080/tcp  healthy
postgres/kafka/redis             healthy   无宿主端口
```

从本机（浏览器视角）实测：

| 检查 | 结果 |
|---|---|
| `http://1.15.146.245:8080/` | 200（SPA） |
| `http://1.15.146.245:8080/actuator/health` | 200 `UP` |
| `http://1.15.146.245:8080/runtime-config.js` | `{"keycloakUrl":"http://1.15.146.245:8081"}` |
| `http://1.15.146.245:8081/realms/triagedeck/.well-known/openid-configuration` | 200，`issuer=http://1.15.146.245:8081/realms/triagedeck` |
| 同域 `/protocol/openid-connect/auth?...redirect_uri=http://1.15.146.245:8080/callback` | 200，渲染出 `Sign in to triagedeck` 登录表单 |
| `https://app.kevivian.com/` | `Connection reset by peer`（云厂商 SNI 拦截，见 §6） |
| `http://app.kevivian.com/` | 302 到 `dnspod.qcloud.com/static/webblock.html`（未备案拦截） |

结论：**用 `http://1.15.146.245:8080` 访问并登录是通的**；当时域名还不可用，与 Compose 无关。
（2026-12-03 23:40 后域名已恢复可用，见 §2.5。）

### 2.5 切到域名 HTTPS 统一入口（2026-12-03 23:35–23:50）

服务器上已有 nginx（80/443）+ Let's Encrypt 证书（`app.kevivian.com`，SAN 仅该域名），
把 `/` 反代到 8080、`/realms/` `/resources/` `/admin/` 反代到 8081。原来的问题是
`KC_HOSTNAME` 与 `KEYCLOAK_ISSUER_URI` 还指向 `http://1.15.146.245:8081`，于是：

- discovery 的 `issuer` 是 IP 明文地址；
- `/runtime-config.js` 下发 `http://1.15.146.245:8081`；
- 浏览器把地址栏 `http://` 升级成 `https://` 打向明文端口 → `ERR_SSL_PROTOCOL_ERROR`
  （服务器 app 日志里的 `Invalid character found in method name [0x16 0x03 0x01...]`
  就是 TLS ClientHello 打到了 8080）。

修复：`.env` 的 `KEYCLOAK_PUBLIC_URL` 改为 `https://app.kevivian.com`，重建 keycloak 与 app。
实测：

| 检查（服务器上 `--resolve ...:127.0.0.1`） | 结果 |
|---|---|
| `https://app.kevivian.com/` | 200 |
| `/actuator/health` | 200 `UP` |
| `/runtime-config.js` | `{"keycloakUrl":"https://app.kevivian.com"}` |
| `/realms/triagedeck/.well-known/openid-configuration` | 200，`issuer=https://app.kevivian.com/realms/triagedeck` |
| PKCE 登录页 | 200，`Sign in to triagedeck`，表单 action 同源 |
| `/resources/...` 静态资源 | 200 |
| `admin-cli` password grant 拿到的 token | `iss=https://app.kevivian.com/realms/triagedeck` |
| 带 token 调 `/api/whoami` | `403 ACCESS_DENIED`（token 有效、缺角色，非 401） |
| 服务器访问公网 `https://app.kevivian.com/` | 200（腾讯云未备案拦截已不存在） |
| 用户浏览器登录 | ✅ 已确认可登录 |

## 3. 必须由你做的事

### 3.1 Actions Secrets（2026-12-16 增补 TCR）

GitHub 仓库 → **Settings → Secrets and variables → Actions → Repository secrets**，确认以下名称存在：

- 部署：`DEPLOY_HOST`、`DEPLOY_USER`、`DEPLOY_SSH_PRIVATE_KEY`、`DEPLOY_KNOWN_HOSTS`、`DEPLOY_PORT`（建议显式写 `22`）
- GitHub 备用 CD 使用 GHCR（`ghcr.io`，登录用 `GITHUB_TOKEN`）与既有 `DEPLOY_*` Secrets（ADR-0084）；Gitee Go 主链路使用「凭证管理」中的 TCR Docker Registry 凭据（`build@docker` 的 `type: cert` + `certificate`）
- 可选：`GITEE_REPO_URL`（仅 Gitee 仓库改为私有时使用）

`sync-from-gitee.yml` 使用 `GITHUB_TOKEN`，无需额外 Secret；`cd.yml` 在 `main` 的 push CI 成功后由 `workflow_run` 自动触发（也支持 `workflow_dispatch` 手动重发）。**不要把任何值发到聊天或提交到仓库。**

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
grep -E '^(TRIAGEDECK_IMAGE_TAG|KEYCLOAK_PUBLIC_URL)=' .env
docker compose -f compose.server.yml ps
curl -fsS http://127.0.0.1:8080/actuator/health
docker compose -f compose.server.yml port keycloak 8080
curl -fsS "$(grep '^KEYCLOAK_PUBLIC_URL=' .env | cut -d= -f2-)/realms/triagedeck/.well-known/openid-configuration" \
  | python3 -c 'import json,sys; print(json.load(sys.stdin)["issuer"])'
```

登录链路的自检（浏览器视角，不再依赖域名）：

```bash
# 1) app 下发的运行期配置里 keycloakUrl 必须等于 KEYCLOAK_PUBLIC_URL
curl -fsS http://1.15.146.245:8080/runtime-config.js
# 2) Keycloak discovery 必须 200，且 issuer 与 app 的 KEYCLOAK_ISSUER_URI 逐字一致
curl -fsS http://1.15.146.245:8081/realms/triagedeck/.well-known/openid-configuration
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
| app 启动约 6 秒后退出，日志含 `天气规则 JSON 顶层必须是对象` | 规则文件路径被挂成了空目录。确认 `ls -ld /opt/triagedeck/weather /opt/triagedeck/weather/weather-alert-rules.json`：前者应为目录，后者应为普通文件或不存在（不存在会被应用自动生成）。见 AGENTS.md §10 |
| OIDC issuer 不一致 | 检查 `.env` 的 `KEYCLOAK_PUBLIC_URL`（`KC_HOSTNAME` 与 `KEYCLOAK_ISSUER_URI` 都由它派生，改一处即可） |
| 回滚后仍不健康 | 不要反复重跑；保留现场、按备份恢复流程处理 |

手动回滚（脚本已自动执行，仅在需要时使用）：

```bash
cd /opt/triagedeck
sed -i 's/^TRIAGEDECK_IMAGE_TAG=.*/TRIAGEDECK_IMAGE_TAG=rollback/' .env
docker compose -f compose.server.yml up -d --wait --wait-timeout 420 postgres keycloak kafka redis app
```

## 6. 公网入口：统一域名 HTTPS，IP 明文只作兜底

**2026-12-03 23:40 起，`https://app.kevivian.com` 已可正常访问。** 此前记录过的
「腾讯云按 SNI 拦截未备案域名」现象，在服务器本机实测时已经消失（服务器 `curl
https://app.kevivian.com/` 返回 200）。当前生效的是 nginx 统一入口：

| 探测 | 结果 |
|---|---|
| `https://app.kevivian.com/` | 200（nginx → app） |
| `https://app.kevivian.com/realms/triagedeck/.well-known/openid-configuration` | 200，issuer 同源 |
| `http://app.kevivian.com/` | 301 → `https://app.kevivian.com/` |
| `http://1.15.146.245:8080` / `:8081` | 仍监听（容器绑定 0.0.0.0），应急可用 |
| `https://1.15.146.245:8080` / `:8081` | 失败（明文端口）——**不要用 HTTPS 访问 IP** |

**关键配置只有一处**：`/opt/triagedeck/.env` 的 `KEYCLOAK_PUBLIC_URL` 必须等于
浏览器地址栏里的那个 origin：

```bash
# 正确（当前生产）
KEYCLOAK_PUBLIC_URL=https://app.kevivian.com
# 改完必须重建 keycloak 与 app（环境变量变了，restart 不生效）
sudo docker compose -f compose.server.yml up -d --wait --wait-timeout 300 keycloak app
```

派生关系：`KC_HOSTNAME = KEYCLOAK_PUBLIC_URL`，
`KEYCLOAK_ISSUER_URI = KEYCLOAK_PUBLIC_URL + /realms/triagedeck`。
nginx 侧配置与安装脚本见 [`reverse-proxy.md`](./reverse-proxy.md)。

realm 侧已包含 `https://app.kevivian.com/callback` 与对应 webOrigin
（`keycloak/realm-export.json`，且 live realm 已用 kcadm 补齐）。
若重建了数据库需要重新补，命令：

```bash
# 在服务器上执行；口令从 /opt/triagedeck/.env 读取，不打印
sudo -n bash -c 'set -a; . /opt/triagedeck/.env; set +a
  docker exec triagedeck-keycloak-1 /opt/keycloak/bin/kcadm.sh config credentials \
    --server http://localhost:8080 --realm master --user admin --password "$KEYCLOAK_ADMIN_PASSWORD"
  docker exec triagedeck-keycloak-1 /opt/keycloak/bin/kcadm.sh update realms/triagedeck -s sslRequired=NONE
  CID=$(docker exec triagedeck-keycloak-1 /opt/keycloak/bin/kcadm.sh \
    get clients -r triagedeck -q clientId=triagedeck-spa --fields id --format csv --noquotes | tail -1)
  docker exec triagedeck-keycloak-1 /opt/keycloak/bin/kcadm.sh update clients/$CID -r triagedeck \
    -s "redirectUris=[\"https://app.kevivian.com/callback\",\"http://1.15.146.245:8080/callback\",\"http://localhost:5173/callback\",\"http://localhost:5174/callback\",\"http://localhost:8080/callback\",\"http://localhost:8082/callback\",\"http://127.0.0.1:5173/callback\",\"http://127.0.0.1:5174/callback\",\"http://127.0.0.1:8080/callback\",\"http://127.0.0.1:8082/callback\"]" \
    -s "webOrigins=[\"https://app.kevivian.com\",\"http://1.15.146.245:8080\",\"http://localhost:5173\",\"http://localhost:5174\",\"http://localhost:8080\",\"http://localhost:8082\",\"http://127.0.0.1:5173\",\"http://127.0.0.1:5174\",\"http://127.0.0.1:8080\",\"http://127.0.0.1:8082\"]"'
```

应急回退到 IP 明文（仅在域名/证书故障时）：

```bash
cd /opt/triagedeck
sudo sed -i 's|^KEYCLOAK_PUBLIC_URL=.*|KEYCLOAK_PUBLIC_URL=http://1.15.146.245:8081|' .env
sudo docker compose -f compose.server.yml up -d --wait --wait-timeout 300 keycloak app
# 浏览器改用 http://1.15.146.245:8080
```

**风险**：IP 明文意味着登录口令在公网明文传输，只作应急；恢复后立刻改回域名。

## 7. 变更记录

| 日期 | 变更 |
|---|---|
| 2026-12-03 | 新建本文；健康判据改为本地校验（方案甲）：公网 health/OIDC 只记日志，不再触发回滚 |
| 2026-12-03 | 修复回滚：部署前备份 Compose 文件并记录运行时文件集合；失败时同时恢复镜像、文件与端口绑定，而非只改 `.env` tag |
| 2026-12-03 | 镜像拉取加固：单次 180s × 4 次 + 回退 `ghcr.io`；merge `4c2372e5` 部署 97s 全绿，IP 明文登录链路实测通过（§2.4） |
| 2026-12-03 | Compose 收敛为两个文件（删 `docker-compose.public.yml` / `compose.debug.yml`，`compose.server.yml` include 基础文件）；公网地址统一走 `KEYCLOAK_PUBLIC_URL`；域名被云厂商拦，改为 IP 明文可用 |
| 2026-12-08 | 备案通过：官网 `https://kevivian.com` 与控制台 `https://app.kevivian.com` 都用域名；IP 入口改为 301 跳转；8080/8081 默认只绑 `127.0.0.1`；客户端配置由 `keycloak-init` 幂等同步（ADR-0024） |
| 2026-12-08 | 修复 CD 首次发布失败：`/opt/triagedeck/keycloak/` 属主是 `ubuntu:ubuntu 755`，部署用户无法覆盖 patch 文件（`install: Permission denied`）。服务器上改为 `ubuntu:deploy 2775`；`deploy-server.sh` 增加写入前的可写性预检与修复命令提示（ADR-0024 补记） |
| 2026-12-03 | 公网入口切到 `https://app.kevivian.com`（nginx 反代 + Let's Encrypt）：`KEYCLOAK_PUBLIC_URL` 改为 https 域名，发现 issuer / runtime-config / 登录页 / 静态资源 / token 端点全部同源通过，用户浏览器登录确认；nginx 配置与安装脚本入库（`deploy/nginx/`、`scripts/install-reverse-proxy.sh`），新增 [`reverse-proxy.md`](./reverse-proxy.md)。见 §2.5、§6 |
