# ADR-0027 部署文件改为原子替换，文件所有者不再阻断 CD

- 状态：接受，已实施
- 日期：2026-12-08
- 影响：`scripts/deploy-server.sh`、`docs/ops/cd-deployment.md`
- 依赖：ADR-0020（配置默认值在仓库、覆盖在服务器）、ADR-0024（域名入口与权限预检）

## 背景

CD 在 `require_writable_target` 处中断：

```
Deployment aborted: file /opt/triagedeck/docker-compose.yml is not writable by deploy.
```

目录 `/opt/triagedeck` 本身可写，但 `docker-compose.yml` 是早前由其他用户（`ubuntu`）创建或
`git clone` 留下的，属主不是 `deploy`。原实现有两个问题：

1. **预检判据错误**：把「目标文件可写」当成前提。实际上覆盖一个已有文件只需要**目录可写**：
   在同目录写临时文件再 `mv` 即可原子替换，`mv` 不需要目标文件的写权限。
2. **写入方式也不支持该场景**：`install -m 644 src dest` 以 `O_TRUNC` 打开目标，目标不可写就
   `Permission denied`；`.env` 的 `>>` 追加与 `sed -i` 同样依赖文件本身可写。

结果是每次换机器、换属主都要运维登录服务器手工 `sudo chown`，否则 CD 一直失败。

## 决策

### 1. 预检只看目录

- `require_writable_dir`：目录必须存在且可写，不可写才阻断并打印 `chown/chmod 2775` 修复命令。
- `require_readable_file`：`.env` 与已存在的 Compose / Keycloak 文件必须**可读**
  （否则 `compose config` 与备份无法进行），不可读时提示 `sudo chmod 644`。

### 2. 所有覆盖改为「临时文件 + mv」

- `install_atomic <mode> <src> <dest>`：`mktemp` 同目录临时文件 → `install` 写入 → `mv -f` 覆盖。
  目标已存在且不可写时打印 `Replacing … via atomic rename` 说明，不阻断。
- `append_line_atomic` / `rewrite_atomic`：`.env` 的追加与整文件改写也走临时文件 + `mv`，
  保持 `600`。
- 应用范围：CD 下发两份 Compose 文件、Keycloak patch、回滚时的文件恢复、天气规则迁移、
  `WEATHER_RULES_HOST_DIR` 写入与废弃变量注释。

### 3. 文档同步

`docs/ops/cd-deployment.md` 的启动前确认改为：目录必须可写、文件必须可读，单文件属主不影响部署；
一次性修复命令同时覆盖 `/opt/triagedeck` 与 `/opt/triagedeck/keycloak`。

## 契约/代码改动清单

- `scripts/deploy-server.sh`：`require_writable_target` 拆成 `require_writable_dir` +
  `require_readable_file`；新增 `install_atomic` / `append_line_atomic` / `rewrite_atomic`，
  替换全部 `install -m 644 <target>`、`>> .env` 与 `sed -i .env`。
- `docs/ops/cd-deployment.md`：权限要求与修复命令。
- 编排文件、应用代码、接口契约均无改动。

## 测试计划

1. `bash -n scripts/deploy-server.sh` 语法检查通过。
2. 从脚本抽取辅助函数做行为测试：
   - 目录可写、目标文件 `444` → `install_atomic` 成功替换且内容正确；
   - 目标文件 `444` 时 `append_line_atomic` / `rewrite_atomic` 成功；
   - 目录 `555` → `require_writable_dir` 拒绝并给出修复命令。
3. 重跑 CD：在 `/opt/triagedeck/docker-compose.yml` 属主不是 `deploy` 的机器上应能直接部署，
   日志出现 `Replacing … via atomic rename`。

## 替代方案

- **继续要求 chown 单个文件**：安全模型没有变化，但每次环境变动都要人工介入，且失败发生在
  CI 里、信息经 GitHub 掩码后面目全非。
- **CD 里用 sudo**：违反「以专用非 root 用户部署」的约束，且 CI 无法交互输入密码。

## 后果

- 正面：目录可写即可完成部署；不再需要为单个文件手工 `chown`；写入仍是原子替换，
  不会出现半写文件。
- 负面：替换后文件属主变为部署用户（这正是期望结果）。若运维刻意把某个文件设为只读来防止
  CD 覆盖，这个保护不再生效——此类需求应改为调整部署脚本或在 Compose 层控制。
- 回滚：还原脚本提交即可回到「文件必须可写」的严格模式。

## 提交记录

- `96c31c6` fix(ops): 部署文件改原子替换，单文件属主不再阻断 CD (T-OPS-07) [ai-generated]
