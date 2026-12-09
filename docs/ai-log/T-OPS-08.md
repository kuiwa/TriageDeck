# T-OPS-08 Keycloak 公网 443 高危通知处置

## 输入

- 腾讯云安全中心高危通知：Keycloak 暴露在公网 443，可被利用组件漏洞做勒索攻击；
  建议「443 不对公网开放 / 升级组件 / 重新检测」。
- 用户提供的前一版方案（另一 agent 的 ADR 0030 草稿），用户要求给出自己的判断。
- 用户约束：合并 PR 由用户手动做；服务器操作可由模型直接 SSH 执行；
  `/admin/` 选 Basic Auth、不加 IP 白名单；一并回收历史调试端口。

## 核实（只读）

- SSH `ubuntu@1.15.146.245` 可用且免密 sudo；`1.15.146.245:8080/8081` 外网 Connection
  refused，说明容器端口已只绑回环；公网只有 nginx 80/443。
- Keycloak 镜像 `26.0` + `start-dev --import-realm`；`/admin/` 无反代层访问控制。
- `/opt/triagedeck` 是 git clone 但 compose 文件被 CD 改过（modified），`git pull` 会冲突，
  只能 `git checkout FETCH_HEAD -- <path>` 取指定文件。
- 服务器无 `htpasswd`、无 `tccli`；keycloak 库 13MB，磁盘余 23G，无 backups 目录。

## 过程

- 静态校验一次通过：`compose config -q`（本地/服务器两套文件）、`bash -n`（两个脚本）。
- 返工 1：`awk -v repl="$multiline"` 报 `newline in string`，改为
  `ENVIRON["ADMIN_ACCESS_DIRECTIVES"]` 传多行替换值。
- 返工 2（服务器实测发现）：模板头部注释里也写了 `@@ADMIN_ACCESS@@`，awk 把「所有含标记的行」
  都换成了 `auth_basic`，第一处落在 server 作用域 → `/actuator/health`、`/realms/**`
  全部 401。修正：模板里占位改为独立一行，awk 只匹配「整行等于占位符」，
  渲染后再断言无残留标记。修复后重新安装，全站恢复 200。
- Keycloak 升级前置验证（不碰生产库）：把升级前 dump 还原到临时库 `keycloak_dryrun`，
  用 `quay.io/keycloak/keycloak:26.8.2 start` 跑临时容器，实测 realm 迁移
  26.6.1→26.8.2 成功、health ready 约 30s、issuer 正确、admin login + Admin REST 200、
  `kcadm update realms/...`（sslRequired / 防爆破）语法有效。验证后删除容器与临时库。
- 决策差异（相对前一版草稿）：不把 443 关掉，也不封 `/realms/master/`（会打断 Admin Console
  登录）；改为 `/admin/` 加锁 + master 防爆破 + 443 default_server 拒绝无 SNI 握手。

## 服务器执行（本次已做，无需用户重复）

- 备份：`/opt/triagedeck/backups/keycloak-pre-26.8.2-20261209T103202Z.dump`（220829 字节，
  `pg_restore -l` 校验 440 个 TOC 条目）；目录改为 `deploy:deploy 750` 供 CD 写入。
- 安装 `apache2-utils`，生成 `/etc/nginx/triagedeck-admin.htpasswd`（用户 `nginx_keycloak`）。
- 用 `--admin-basic-auth` 安装 nginx（`/opt/triagedeck` 里的模板与脚本已同步为本分支版本）。
- UFW 删除 `8080/tcp`、`8081/tcp`、`8443/tcp`（含 v6），保留 22/80/443。
- 实测：`/actuator/health` 200、discovery 200（issuer 正确）、`/admin/` 401、
  带凭据 302 到 `/admin/master/console/`、官网 200、`www` 301、`curl -k https://<IP>/` 握手失败。

## 人工改动

- 待用户合并 PR 触发 CD（Keycloak 26.0→26.8.2）；安全组与腾讯云「重新检测」需控制台权限。
