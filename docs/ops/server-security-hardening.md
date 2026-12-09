# Ubuntu 演示服务器安全加固跟踪

> 状态：执行跟踪（不代表生产环境安全认证）  
> 适用：通过 Nginx 对外提供服务的 Ubuntu 24.04 演示服务器  
> 原则：每次实际操作后更新下表状态、完成日期和验证证据；未验证的事项不得标记为「已完成」。

> ⚠️ **现状（2026-12-03）**：本文提到的 `/opt/triagedeck/compose.debug.yml` 已删除；
> 端口绑定现在由 `compose.server.yml` 的 `TRIAGEDECK_APP_HOST_BIND` / `TRIAGEDECK_KEYCLOAK_HOST_BIND` 控制。

## 1. 当前基线

只读检查时间：2026-12-02（UTC+8）。未检查或无法从服务器确认的云厂商控制台设置，明确列为待核实。

| 项目 | 检查结果 |
|---|---|
| UFW | active；默认拒绝入站、允许出站；SSH 仅允许当前管理来源；80/443 对外开放；8080/8081 按用户决定临时对所有 IPv4 开放 |
| SSH | 监听 TCP 22；公钥认证开启；`PasswordAuthentication no`、`PermitRootLogin no`；UFW SSH 来源规则为当前管理来源 |
| Nginx | 监听 TCP 80/443；将 `/realms/`、`/resources/`、`/admin/` 代理到 Keycloak，将 `/` 代理到 App |
| Docker 发布端口 | App `0.0.0.0:8080`、Keycloak `0.0.0.0:8081`（临时 IPv4 调试）；PostgreSQL 无宿主机端口；Redis/Kafka 未发布宿主机端口。Keycloak 未绑定 IPv6 |
| 外部连通性抽查 | 当前 TCP 8080、8081 可连（App health 与 OIDC discovery 均返回 200）；5432 不可连。仅代表检查来源，不代替云防火墙完整规则审查 |
| 公网 HTTPS 故障排查 | 外部 HTTP 收到指向 `dnspod.qcloud.com/static/webblock.html` 的 302；外部 HTTPS TCP 可连但 TLS 握手被重置。拦截页为备案相关页面（标题为「备案」，含腾讯云备案控制台入口），具体域名状态待控制台核实。服务器本机 Nginx HTTPS、App 和 Keycloak 上游均返回 200；Nginx 配置测试通过 |
| 自动安全更新 | `unattended-upgrades` 为 enabled 且 active |
| 云厂商防火墙/安全组 | 未登录控制台检查，状态未知 |

## 2. 执行状态

状态定义：`待执行`、`进行中`、`已完成`、`受阻`。已完成项必须填写验证证据；遇到需要确认的管理 IP 或云厂商控制台权限时，记录阻塞原因，不要自行放宽规则。

| # | 步骤 | 状态 | 完成日期 | 验收条件 / 证据 |
|---|---|---|---|---|
| 1 | 收紧云厂商入站规则 | 进行中 | — | 当前保留 SSH 22、HTTP/HTTPS 80/443，并按用户确认临时允许所有 IPv4 访问 8080/8081；Postgres 5432 外部不可达。尚需核对其他服务端口规则；备案完成且 HTTPS 验证正常后关闭 8080/8081 公网规则 |
| 2 | 收紧 Docker 宿主机端口 | 进行中 | 2026-12-02 | `/opt/triagedeck/compose.debug.yml` 移除 Postgres 宿主机端口，并将 Keycloak 限定为 IPv4 发布；App/Keycloak 仍按用户要求对所有 IPv4 开放调试，待调试结束后改为仅 loopback |
| 3 | 启用 UFW | 已完成 | 2026-12-02 | UFW active；默认 deny incoming、allow outgoing；SSH 限制为当前管理来源；80/443 开放；8080/8081 仅有 IPv4 规则。Docker 发布端口仍以云安全组规则控制 |
| 4 | 收紧 SSH 登录策略 | 已完成 | 2026-12-02 | `sshd -t` 成功；`sshd -T` 显示 `passwordauthentication no`、`permitrootlogin no`、`pubkeyauthentication yes`；UFW 启用后新密钥会话验证成功 |
| 5 | 限制 Keycloak 管理入口 | 进行中 | 2026-12-09 | 8081 已只绑 `127.0.0.1`（外网 Connection refused）且 UFW 8080/8081 规则已删除；`/admin/` 由 nginx 控制（Basic Auth 或 deny all，见 ADR-0030）。待验证：外网 `/admin/` 返回 401/403、带凭据可进 |
| 6 | 验证公网暴露面与服务可用性 | 受阻 | — | 8080 App health、8081 OIDC discovery 可从公网返回 200；5432 不可达。域名 HTTPS 仍受 Tencent DNSPod 备案拦截，需完成 ICP 备案后复测 |
| 7 | 确认备份与恢复方式 | 待执行 | — | 明确业务库和 Keycloak 库的备份位置、访问权限与恢复步骤；备份不只保存在本机 |
| 8 | 自动安全更新 | 已完成 | 2026-12-02 | 只读检查结果：`unattended-upgrades` enabled 且 active；后续定期复核服务状态 |

## 3. 操作顺序与安全注意事项

### 3.1 公网入口与临时调试例外

云厂商防火墙/安全组和 UFW 都要保留 SSH 管理入口及 HTTP/HTTPS。当前按用户决定，TCP 8080/8081 临时允许所有 IPv4 来源，仅用于备案前调试；这会让 App 与 Keycloak 直接暴露公网，且 `8081` 可绕过 Nginx 到达 Keycloak 管理路径。关闭条件是 **ICP 备案完成且 HTTPS 验证正常**，之后删除两条公网放行规则并将容器端口改为 loopback。

不要开放 PostgreSQL、Redis、Kafka 等基础服务端口。Docker 发布端口可能绕过 UFW 的常规过滤，因此对 Docker 端口的公网来源限制以云安全组为准；不要把 UFW 状态当作 Docker 端口的唯一保护。

### 3.2 Compose 端口

服务器当前使用本地文件 `/opt/triagedeck/compose.debug.yml`（不在仓库中）：Postgres 不发布宿主机端口，Keycloak 只绑定 IPv4 `0.0.0.0:8081`。App 容器端口 `8080` 与 [application.yaml](../../app/src/main/resources/application.yaml) 的 `server.port` 一致，仍为 IPv4 公网调试端口。后续 Compose 操作需同时指定两个文件：

```bash
cd /opt/triagedeck
docker compose -f docker-compose.yml -f compose.debug.yml ps
docker compose -f docker-compose.yml -f compose.debug.yml up -d
```

调试结束后，按 [ubuntu-24.04-server-setup.md](./ubuntu-24.04-server-setup.md) §4.3 收回 App/Keycloak 的公网绑定，改为 `127.0.0.1` 供 Nginx 代理。

> 注意：[interface-latency-optimization.md](./interface-latency-optimization.md) 中存在将 `8080/8081` 暴露到公网的旧操作说明；本服务器加固时不要照做。

### 3.3 启用 UFW 前避免 SSH 锁定

确认云防火墙和 UFW 都允许当前管理来源访问实际 SSH 端口；先添加放行规则，再启用 UFW。保持当前 SSH 会话不退出，并从另一个终端验证新连接成功后再结束旧会话。

示例（SSH 地址必须替换为管理员实际公网 IP；8080/8081 规则仅在获准的临时调试期保留）：

```bash
sudo ufw default deny incoming
sudo ufw default allow outgoing
sudo ufw allow from 203.0.113.10/32 to any port 22 proto tcp
sudo ufw allow 80/tcp
sudo ufw allow 443/tcp
sudo ufw allow from 0.0.0.0/0 to any port 8080 proto tcp
sudo ufw allow from 0.0.0.0/0 to any port 8081 proto tcp
sudo ufw status numbered
sudo ufw enable
sudo ufw status verbose
```

调试端口规则使用 IPv4 网段，避免无意开放 IPv6。UFW 只是纵深防护，不能替代云厂商防火墙，也不能替代 Docker 端口绑定检查。

### 3.4 收紧 SSH 和 Nginx 管理入口

只有在密钥登录已从新会话验证后，才关闭 SSH 密码认证和 root 登录。修改 SSH 配置后先运行 `sudo sshd -t`，再重载 SSH 服务并再次验证新连接。

Keycloak 的 `/realms/` 和 `/resources/` 是登录流程使用的路径，不要一并封禁。限制 `/admin/` 后，验证普通用户登录仍正常、非管理员来源无法打开管理界面。

## 4. 每次更新状态时的记录格式

完成或尝试一项后，更新第 2 节对应行，并在下方追加记录。不要记录密码、令牌、私钥内容或 `.env` 内容。

```text
日期（UTC+8）：
步骤编号：
状态变更：待执行 → 进行中 / 已完成 / 受阻
执行摘要：
验证证据：
回滚方式或阻塞原因：
```

临时公网调试例外与关闭条件已由用户确认。服务器主机与 Compose 已执行部分加固；公网域名仍受 ICP 备案拦截。

## 5. 实施过程记录

### 2026-12-02（UTC+8）

- 用户确认调试期允许所有 IPv4 访问 8080/8081，备案完成且 HTTPS 正常后关闭。
- 收紧 Compose：新增服务器本地覆盖 `/opt/triagedeck/compose.debug.yml`；Postgres 不再发布宿主机端口，Keycloak 8081 只绑定 IPv4。App 8080 与 Keycloak 8081 外部探测均返回 200；Postgres 5432 外部不可达。
- 收紧 SSH：新增 `/etc/ssh/sshd_config.d/00-triagedeck-hardening.conf`，关闭密码认证与 root 登录；`sshd -t` 成功，UFW 启用后密钥新会话成功。
- 启用 UFW：默认拒绝入站；SSH 仅允许当前管理来源；80/443 及经用户确认的临时 IPv4 调试端口可入站。UFW 不应被视为 Docker 发布端口的唯一边界。
- 受阻项：Keycloak `/admin/` 仍可经公开 8081 直达；域名 HTTPS 仍需 ICP 备案/接入完成后复测。Postgres 备份与恢复方式仍待确认。

### 2026-12-09（UTC+8）

- 背景：腾讯云安全中心高危通知「Keycloak 暴露在公网 443，可被利用组件漏洞勒索」。
- 核实：443 的唯一监听者是宿主机 nginx，`/realms/` `/resources/` `/admin/` 反代到
  `127.0.0.1:8081`；8080/8081 本身已只绑回环（外网 Connection refused），
  真实暴露面是 **`/admin/` 无鉴权 + Keycloak 26.0 + start-dev**（ADR-0030）。
- Keycloak：镜像 `26.0 → 26.8.2`，`start-dev → start`（生产模式，`KC_HTTP_ENABLED=true`、
  `KC_CACHE=local`、`KC_BOOTSTRAP_ADMIN_*`）；`keycloak-init` 幂等设置
  `triagedeck` realm `sslRequired=external`、master realm 防爆破。
- 升级备份：`deploy-server.sh` 在 `compose up` 前 `pg_dump -Fc keycloak` 到
  `/opt/triagedeck/backups/`（保留 10 份）；部署前预检拒绝 `TRIAGEDECK_*_HOST_BIND=0.0.0.0`。
- 接入层：`/admin/` 由 nginx 访问控制保护（htpasswd 只在服务器），
  两个 HTTPS 站点加 `server_tokens off` + HSTS，新增 443 `default_server` +
  `ssl_reject_handshake`（IP 扫描在握手阶段被拒）。
- 主机防火墙：删除 UFW 的 `8080/tcp`、`8081/tcp`、`8443/tcp` 放行（保留 22/80/443）。
- 待办（需控制台权限）：腾讯云安全组同步删除 8080/8081/8443 入站，然后用
  「重新检测」验证；若 `/realms/triagedeck` 仍被判为暴露，按公开 OIDC 端点提交申诉说明。
