# ADR-0030 Keycloak 公网 443 暴露与组件版本风险处置

- 状态：已实施（待服务器验证与腾讯云复检）
- 日期：2026-12-09
- 影响：`docker-compose.yml`、`compose.server.yml`（注释）、`deploy/nginx/*`、
  `scripts/install-reverse-proxy.sh`、`scripts/deploy-server.sh`、`keycloak/realm-export.json`、
  `.env.example`、`docs/ops/*`
- 依赖：ADR-0020（默认配置在仓库、覆盖在服务器）、ADR-0024（域名入口）、ADR-0027（部署原子替换）

## 背景

腾讯云安全中心给出高危通知：**Keycloak 服务暴露在公网 443 端口**，攻击者可利用该组件漏洞
进行勒索攻击（加密数据或文件）。建议为「443 不对公网开放 / 升级组件 / 重新检测」。

先纠正暴露面的事实，否则会修错地方。服务器（2026-12-09 实测）上 443 的唯一监听者是
宿主机 nginx，Keycloak 自己只监听容器内 8080，映射到 `127.0.0.1:8081`：

```text
扫描器 → <公网IP>:443 / app.kevivian.com:443
        → 宿主机 nginx（唯一 443 监听者）
        → /realms/、/resources/、/admin/ 反代到 127.0.0.1:8081（Keycloak）
```

实测证据：

| 项 | 结果 |
|---|---|
| `ss -ltnp` | 公网仅 nginx `0.0.0.0:80 / [::]:443`；8080/8081 是 `127.0.0.1` 的 docker-proxy |
| 外网探测 | `1.15.146.245:8080 / 8081` → Connection refused；`8443 / 5432 / 6379` → 超时 |
| Keycloak | `quay.io/keycloak/keycloak:26.0`，启动命令 `start-dev --import-realm` |
| nginx | `location /admin/` 直接反代，无任何访问控制 |

因此 443 不可能关（OIDC 登录、SPA、`/api` 都在这一个入口），真正的风险是四点：

1. **组件旧**：镜像固定 `26.0`（2024-10），26 系列最新安全补丁为 `26.8.2`（2026-11），
   中间 8 个 minor 含多个安全修复；扫描器正是靠版本指纹报的高危。
2. **用开发模式跑公网**：`start-dev` 跳过生产默认值与缓存配置，官方明确不建议用于公网。
3. **管理面裸奔**：`/admin/`（Admin Console + Admin REST）公网可达，master realm 登录端点公开，
   可被无限次尝试密码。
4. **升级无兜底**：26.0→26.8 的 DB schema 迁移不可逆，而 CD 是 push 后全自动执行。

## 决策

### 1. 组件层：升级镜像并改用生产模式

- `keycloak` 与 `keycloak-init` 镜像 `26.0 → 26.8.2`。
- `command: start-dev --import-realm` → `start --import-realm`，并显式补：
  - `KC_HTTP_ENABLED=true`：TLS 由宿主机 nginx 终止，反代模式必需；
  - `KC_CACHE=local`：单节点，不尝试组播发现；
  - `KC_BOOTSTRAP_ADMIN_USERNAME/PASSWORD`：26.x 起 `KEYCLOAK_ADMIN*` 已废弃；
  - healthcheck 增加 `start_period: 180s`：生产模式首启要构建 provider + 迁移 schema，
    否则 `docker compose up --wait` 会把「还在启动」误判为 unhealthy 并触发自动回滚。

### 2. 接入层：`/admin/` 加一层 nginx 访问控制

`/admin/` 是 Keycloak 管理后台，普通用户完全用不到，但没有它运维就进不去后台。取舍是
**保留路径、加锁**，而不是删掉：

- `deploy/nginx/triagedeck.conf` 留 `@@ADMIN_ACCESS@@` / `@@ADMIN_MAP@@` 占位，由
  `scripts/install-reverse-proxy.sh` 渲染：
  - 凭据文件存在（或显式 `--admin-basic-auth`）→ `auth_basic` + `auth_basic_user_file`；
  - 没有凭据文件且未显式开启（`--no-admin-access`，或默认 `auto`）→ `deny all`（失败关闭）。
- **Bearer 放行（关键）**：Admin Console 的 SPA 用 `Authorization: Bearer <token>` 调
  `/admin/serverinfo`、`/admin/realms/**`。`Authorization` 只有一个，SPA 设置 Bearer 后
  浏览器缓存的 Basic 凭据就被顶掉，nginx 于是对每个 XHR 返回 401，控制台登录成功后立刻
  跳回登录页（实测现象：登录「成功」后弹回、再登录一直循环）。因此 Basic 的 realm 名改为
  变量：`map $http_authorization $td_admin_basic { default "…"; "~*^Bearer " "off"; }`，
  带 Bearer 的请求跳过 Basic 交给 Keycloak 校验令牌，其余请求仍要 Basic。
  未携带任何凭据的请求仍是 401，扫描器拿不到管理面。
- 凭据文件固定在服务器 `/etc/nginx/triagedeck-admin.htpasswd`，**不进仓库**；
  脚本在 `--admin-basic-auth` 但文件缺失时直接报错并给出 `htpasswd -c` 命令。
- `/realms/`、`/resources/` 保持公开：前者是 OIDC 发现/令牌/登录页，后者是登录页静态资源。
- **不封 `/realms/master/`**：Admin Console 的登录端点就在 master realm 下，封了后台打不开；
  改为在 master realm 开防爆破（见第 3 点）。

### 3. 认证层：realm 安全基线

- `triagedeck` realm `sslRequired: none → external`：公网请求必须走 HTTPS（nginx 已终止 TLS，
  通过 `KC_PROXY_HEADERS=xforwarded` 传递），`localhost` 与容器内私网调用不受影响，本地开发
  不需要改任何东西。
- `master` realm 开 `bruteForceProtected`（10 次失败、60s 起递增、上限 900s、非永久锁定）。
  已知取舍：持续攻击会临时锁定 `admin`，最长 15 分钟自解，重启 keycloak 可立即解除。
- 这两项都写进 `keycloak-init`（kcadm 幂等 update），因为 `--import-realm` 只在 realm
  不存在时导入，已有数据库不会跟随 `realm-export.json` 变化。

### 4. 端口层：容器端口只绑回环

- `docker-compose.yml` 全部发布端口绑 `127.0.0.1`：`5432`、`6379`、`19092`、`8080`、`8081`。
  本地开发仍可用 `localhost`，但不再在酒店/公网 WiFi 下把数据库与 Keycloak 暴露给同网段。
- `deploy-server.sh` 部署前预检：`TRIAGEDECK_APP_HOST_BIND` / `TRIAGEDECK_KEYCLOAK_HOST_BIND`
  为 `0.0.0.0` 或 `::` 时直接失败，并提示用 SSH 隧道排障。历史上「临时开放 8080/8081 调试」
  的路径就此关掉。
- 服务器侧清理 UFW 里残留的 `8080/tcp`、`8081/tcp`、`8443/tcp` 放行（实际已被回环绑定挡住，
  属冗余规则）。

### 5. 升级可回滚：CD 前自动备份 Keycloak 库

`deploy-server.sh` 在 `compose up` 之前执行
`pg_dump -U triagedeck -Fc keycloak`，落到 `/opt/triagedeck/backups/`（`.gitignore` 已忽略），
保留最近 10 份、模式 `600`。按用户确认的口径：**备份失败只告警不阻断**部署，
恢复步骤写在 `docs/ops/cd-deployment.md` §0.4。

### 6. TLS 指纹与兜底站点

- 两个 HTTPS 站点加 `server_tokens off`（不暴露 nginx 版本）与
  `Strict-Transport-Security: max-age=31536000`（不加 `includeSubDomains`）。
- `deploy/nginx/triagedeck-ip.conf` 新增 `listen 443 ssl default_server` +
  `ssl_reject_handshake on;`：用 IP 打 443 或 SNI 不匹配任何域名时，TLS 握手在证书交换前
  被中止，扫描器拿不到 Keycloak 指纹。

## 契约/代码改动清单

| 文件 | 改动 |
|---|---|
| `docker-compose.yml` | keycloak/keycloak-init 镜像 `26.8.2`；`start --import-realm`；`KC_HTTP_ENABLED`、`KC_CACHE=local`、`KC_BOOTSTRAP_ADMIN_*`；healthcheck `start_period: 180s`；全部 ports 绑 `127.0.0.1`；`keycloak-init` 增加 realm 安全基线 update |
| `compose.server.yml` | 仅更新注释：`0.0.0.0` 绑定会被 `deploy-server.sh` 拒绝 |
| `deploy/nginx/triagedeck.conf` | `/admin/` 改为 `@@ADMIN_ACCESS@@` 占位；两处 `server_tokens off`；443 加 HSTS |
| `deploy/nginx/triagedeck-ip.conf` | 新增 443 `default_server` + `ssl_reject_handshake on` |
| `scripts/install-reverse-proxy.sh` | `--admin-basic-auth` / `--no-admin-access`；渲染 `@@ADMIN_ACCESS@@`；`--admin-basic-auth` 缺文件时报错 |
| `scripts/deploy-server.sh` | 拒绝 `0.0.0.0` / `::` 绑定；`compose up` 前自动 `pg_dump keycloak`（保留 10 份，失败告警） |
| `keycloak/realm-export.json` | `sslRequired: none → external` |
| `.env.example` | 说明 `0.0.0.0` 会被部署预检拒绝 |
| `.gitignore` | 忽略服务器上的 `/backups/` |
| `README.md` | 本地端口只绑回环；服务器 `/admin/` 默认不开放 |
| `docs/ops/reverse-proxy.md` | 新增 §2.2 `/admin/` 访问控制、§2.3 443 拒绝握手与验证命令 |
| `docs/ops/cd-deployment.md` | 新增 §0.4 升级前备份与 DB 回滚步骤 |
| `docs/ops/server-security-hardening.md` | 记录本次处置、UFW 清理与控制台待办 |
| `docs/ai-log/T-OPS-08.md` | 本任务记录 |

接口契约、DDL、前端类型、错误码均无改动；不涉及跨模块 import，不新增依赖，不在 Controller
写业务逻辑，符合 AGENTS.md 硬约束。

## 测试计划

静态：

1. `docker compose -f docker-compose.yml config -q` 通过。
2. `TRIAGEDECK_IMAGE_TAG=<40位sha> KEYCLOAK_PUBLIC_URL=https://app.kevivian.com docker compose -f docker-compose.yml -f compose.server.yml config -q` 通过。
3. `bash -n scripts/install-reverse-proxy.sh scripts/deploy-server.sh` 通过。
4. 模板渲染：`@@ADMIN_ACCESS@@` 在两种模式下分别渲染为 `auth_basic` / `deny all`，无残留占位。
5. 服务器 `sudo nginx -t` 通过（安装脚本内已包含）。

升级后（服务器）：

6. `docker compose -f compose.server.yml images keycloak` 为 `26.8.2`，容器 healthy。
7. `curl -sI https://app.kevivian.com/admin/` → **401**（Basic Auth）；带 `-u` → 302/200。
8. `curl -kI https://<公网IP>/` → 握手失败（不是 200/301/403）。
9. `curl -s https://app.kevivian.com/realms/triagedeck/.well-known/openid-configuration` → 200，
   `issuer` 为 `https://app.kevivian.com/realms/triagedeck`。
10. 浏览器回归：admin / operator / viewer / guest 各登录一次，无「登录后又跳登录」；
    Admin Console 经 Basic Auth 后可进；`https://app.kevivian.com/actuator/health` 为 UP。

运维：

11. 腾讯云安全组删除 8080/8081/8443 入站后，`nc -vz <IP> 8081` 失败；控制台「重新检测」。

## 替代方案

- **关闭公网 443**：能彻底消警，但控制台、OIDC 登录、`/api` 一起不可用，业务中断，放弃。
- **Keycloak 完全不映射宿主端口**：生产可行（app 走 `keycloak:8080`、nginx 走 127.0.0.1），
  但本地开发需 `localhost:8081`，且 `localhost` 绑定已经是安全默认值，收益不抵改动面，放弃。
- **在 Keycloak 侧限制 Admin Console 访问**：Keycloak 自带的 admin 访问控制随版本变化、
  且与 Casbin 授权模型混在一起，边界不清；统一放接入层（nginx）更可审计，放弃。
- **封 `/realms/master/`**：会让 Admin Console 无法登录，属自伤，放弃。
- **Cloudflare 橙云 + 只放行 CF 回源 IP**：能彻底隐藏源站 443，但要改灰云/橙云、
  影响 certbot 与备案验证链路，超出本次范围，另立任务评估。
- **在 nginx 对 `/admin/` 只做 IP 白名单**：单人运维下换网络就锁死自己；
  选择 Basic Auth（任何 IP 只要持凭据即可），IP 白名单作为可选加强。

## 后果

- 正面：公网拿不到 Keycloak 管理后台（除非持有 nginx 凭据）；管理面与用户登录面在接入层
  分离；组件漏洞随 `26.8.2` 修复；`sslRequired=external` 阻止明文令牌端点；容器端口不再可能
  被「排障时改成 0.0.0.0」长期遗留；升级有库级备份可回滚。
- 负面：进 Admin Console 需多输一次 nginx 账号密码；运维需在服务器维护 htpasswd 文件；
  master 防爆破在遭遇持续攻击时会临时锁定 admin（最长 15 分钟）；`start` 模式首启更慢，
  部署窗口预计增加 1–3 分钟。
- 管理入口收敛：统一用 `/admin/`（Keycloak 302 到 `/admin/master/console/`），控制台顶栏按钮
  同步改为该地址并只对业务角色 `admin` 显示。原先把按钮拼成 `/admin/{realm}/console/`，
  那是 realm 作用域控制台，要求 `realm-management` 客户端下的 `realm-admin`，本项目角色体系
  并不提供，点进去必然失败。曾考虑让 nginx 把 master 控制台地址改写回 `/admin/`，但 Keycloak
  管理控制台的 SPA 依赖 `/admin/{realm}/console/` 路径解析 realm，改写会破坏路由，故放弃。
- 回滚：nginx 侧回退模板并重装（配置有备份）；Keycloak 侧必须**先恢复升级前 dump 再回退镜像**，
  不能只换 tag（旧版本不认识新 schema）。数据库恢复步骤见 `docs/ops/cd-deployment.md` §0.4。

## 提交记录

- commit-id: `6827efb`
- 提交信息：`T-OPS-08(ops): Keycloak 公网 443 高危处置（升级 26.8.2 + /admin/ 加锁 + 端口收敛） [ai-generated]`
