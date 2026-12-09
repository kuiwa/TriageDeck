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

- 一次通过静态校验：`compose config -q`（本地/服务器两套文件）、`bash -n`（两个脚本）。
- 遇到并修正：`awk -v repl="$multiline"` 报 `newline in string`，改为
  `ENVIRON["ADMIN_ACCESS_DIRECTIVES"]` 传多行替换值。
- 决策差异（相对前一版草稿）：不把 443 关掉，也不封 `/realms/master/`（会打断 Admin Console
  登录）；改为 `/admin/` 加锁 + master 防爆破 + 443 default_server 拒绝无 SNI 握手。

## 人工改动

- 待用户合并 PR 触发 CD；安全组与腾讯云「重新检测」需控制台权限。
