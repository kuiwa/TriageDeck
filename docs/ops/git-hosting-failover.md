# 国内托管与双 CI/CD 发布方案（Gitee + Gitee Go + TCR + GitHub 备用）

> 状态：仓库侧已实现（ADR-0072）；Gitee Go / TCR / GitHub Secrets 等云端配置待完成
> 读者：运维 / 开发者
> 关联：[cd-deployment.md](./cd-deployment.md)、[deployment-runbook.md](./deployment-runbook.md)

> **2026-12-22 起暂停 Gitee Go 自动触发（ADR-0126）**：`.workflow/MasterPipeline.yml` 保留但 `stages` 全部注释、`triggers.push` 不再监听 `main`（改为不可达占位分支），push Gitee 不再触发流水线或上报失败红叉；请在 Gitee Go 控制台同步停用 `master-pipeline`。恢复自动发布时按文件内注释还原并在控制台重新启用。本地测试门禁仍由 `local-pipeline-test` skill 执行。

## 1. 目标与结论

- **主链路**：本地只推 Gitee `main` → Gitee Go 测试 / 构建镜像 / 推腾讯云 TCR / 服务器部署。
- **备用链路**：GitHub 保留代码备份与备用 CI/CD；GitHub Actions 定时从 Gitee 同步 `main`（`GITHUB_TOKEN`，不触发其他 workflow）；Gitee Go 免费额度耗尽时手动触发 GitHub `cd.yml`。
- **镜像仓库**：Gitee Go 推腾讯云 TCR；GitHub CD 推 GHCR，服务器 `.env` 当前指向 `ghcr.dockerproxy.net/kuiwa/triagedeck`，由 GitHub CD 传入 `TRIAGEDECK_CANONICAL_REGISTRY=ghcr.io` 校验 digest（ADR-0084，共享脚本未改）。
- **防重复部署**：Gitee Go 自动触发；GitHub `cd.yml` 仅 `workflow_dispatch` 手动触发；服务器侧 `triagedeck-deploy` 用 `flock` + Gitee 权威 `main` SHA + `.env` 当前 tag 仲裁兜底。

```
本地 origin=Gitee（默认只推 Gitee）
  → Gitee main
  → Gitee Go: test → build@docker → TCR → shell@agent → triagedeck-deploy → deploy-server.sh
  → 服务器 /opt/triagedeck → app 从 TCR 拉取

GitHub Actions sync-from-gitee (cron/手动, GITHUB_TOKEN)
  → GitHub main 代码备份（不触发 GitHub CI/CD）
  → CI 在 main 成功后自动触发 cd.yml（或手动 workflow_dispatch）
      → build/push GHCR → SSH deploy-server.sh（经 ghcr.dockerproxy.net 拉取）
```

## 2. 免费额度与容量

| 项 | 官方口径 | 备注 |
|---|---|---|
| Gitee 仓库 | 公共仓库免费 | 当前仓库约 31MB，无 LFS |
| Gitee Go | 单仓 200 分钟永久 + 个人/组织每月 500 分钟；另一计费页为每月 1000 核分（2C4G 折算 500 分钟） | 以开通后控制台为准；仅 `main` 自动触发 |
| 腾讯云 TCR 个人版 | 不收费、可直接开通，共享服务、不承诺 SLA | 中国大陆仅广州部署个人版；配额：10 命名空间/地域、广州 500 仓库、单镜像 100 版本；单镜像大小官方未列硬限 |
| GitHub Actions（备用） | 公共仓库标准 runner 免费且不计分钟 | 仓库当前为 public；私有化后受 2000 分钟/月约束 |
| 650MB 镜像 | 首推约 650MB；后续同代码基线只新增变化层（约 100MB 级） | TCR 按层去重；保留 10 个版本通常数 GB 量级；需实测耗时与占用 |

> Gitee Go 额度用完并不阻塞发布：按 §4 切到 GitHub Actions 手动发布即可。仍建议减少无效触发（只监听 `main`，合并提交/文档提交批量推送）。

## 3. 前置配置步骤

以下占位符 `<...>` 必须替换为实际值；密码、私钥、Token 只放云控制台/GitHub Secrets/服务器本地，不写入仓库、聊天或日志。

### 3.1 Gitee 与 Gitee Go

1. 登录 gitee.com 完成实名认证（Gitee Go 开通要求绑定手机号，私有仓/镜像通常也需要实名）。
2. 在仓库「服务 → Gitee Go」开通流水线，记录控制台显示的免费额度。
3. 在 Gitee 个人设置 →「流水线 Gitee go」→「凭证管理」（<https://gitee.com/profile/credentials>）新建 Docker Registry 凭据：
   - 名称/标识示例：`triagedeck-tcr`
   - 服务器地址（server）：`ccr.ccs.tencentyun.com`
   - 用户名（username）：腾讯云账号 ID
   - 密码（password）：TCR 个人版访问凭证
   - 保存后把凭据的**标识/UID**填入 `.workflow/MasterPipeline.yml` 的 `build@docker.certificate`。
   - `build@docker` 使用 `type: cert` + `certificate: <凭据标识>`，不要用 `type: account` 配 `${TCR_USERNAME}`/`${TCR_PASSWORD}`：Gitee Go 插件不会替换这些自定义变量，会以匿名身份推送并报 `insufficient_scope`。
   - 若使用 `shell@agent` 主机组部署，可选配置 `DEPLOY_REPO_URL`（默认公共 Gitee HTTPS 地址）。
4. 在 Gitee Go「主机组管理」创建主机组，配置见 §3.1.1；agent 必须以 `deploy` 等非 root 部署用户运行，且该用户能执行 `docker compose`。
5. 导入仓库根目录 `.workflow/MasterPipeline.yml` 为 `master-pipeline` 流水线（文件已随仓库提供）。首次保存前在控制台确认：
   - `build@gradle` 可选 JDK 是否包含 21（项目使用虚拟线程，必须 JDK 21）；
   - `build@docker` 的 `certificate` 是否为上述 Docker Registry 凭据的标识/UID，`tag` 是否为 `<TCR 命名空间>/triagedeck:${GITEE_COMMIT}`（registry 由凭据的 server 决定）；
   - `shell@agent` 需用 `hostGroupID` 映射绑定主机组与主机（控制台生成的 YAML 已是该格式）：
     ```yaml
     hostGroupID:
       ID: triagedeck-deploy
       hostID:
         - <AGENT_UUID>
     ```
     只写 `hostGroupID: triagedeck-deploy` 或 `agentGroup`/`agents` 都不会被解析，部署阶段会报 `agents not available`。
     主机 UUID 可在 Gitee Go 主机管理查看，或从主机组接口 `agents[].uuid` 获取。
6. 部署密钥：`cd.yml` 备用链路继续使用 GitHub 现有 `DEPLOY_SSH_PRIVATE_KEY`；Gitee Go 主机组 agent 不走 SSH 密钥（直接由 agent 在服务器执行脚本）。

#### 3.1.1 Gitee Go 主机组与 agent（`triagedeck-deploy`）

`.workflow/MasterPipeline.yml` 的 `deploy_server` 步骤通过 `shell@agent` 在主机组上执行脚本；
若主机组没有在线 agent，任务会直接失败且没有日志，job message 为 `agents not available`。

1. Gitee Go → 主机管理 → 新建主机组：类型「自主导入」、名称自取（如 `TriageDeck 部署`）、
   **主机组标识填 `triagedeck-deploy`**、操作系统 Linux、授权仓库勾选 `altitude2021/TriageDeck`。
2. 进入主机组 → 添加主机，复制页面生成的一次性安装命令（含有效期），在服务器上以 `deploy`
   用户执行。命令形如（`<TOKEN>` 由控制台生成，不要写入仓库或聊天）：

   ```bash
   curl -k -L https://gitee-agent-shell.gz.bcebos.com/agent/gitee-go-runner-linux-amd64 -o gitee-go-runner \
     && chmod +x gitee-go-runner \
     && ./gitee-go-runner -u https://server-agent.gitee.com/gitee_sa_server \
          -t "labelId=<ID>&token=<TOKEN>&sign=<SIGN>&timestamp=<TS>" manager -g --first-install -c "10"
   ```

   安装程序会先在前台监控 120 秒，随后 agent 以 `deploy` 用户在后台运行（PID 的父进程为 1，
   日志在 `~deploy/.agent/<AGENT_UUID>.log`）；按 Ctrl+C 不会停止后台 agent。
3. 记录输出中的 `apply agent uuid`（记为 `<AGENT_UUID>`），以后重连命令为：

   ```bash
   /home/deploy/gitee-go-runner start -t <AGENT_UUID> \
     -u https://server-agent.gitee.com/gitee_sa_server -l info -g -c 10
   ```

4. 用 systemd 托管，实现开机自启与异常自动重启（由有 sudo 权限的账号执行，`<AGENT_UUID>` 只放服务器）：

   ```bash
   sudo tee /etc/systemd/system/gitee-go-runner.service >/dev/null <<'EOF'
   [Unit]
   Description=Gitee Go Runner Agent (deploy user, host group triagedeck-deploy)
   After=network-online.target
   Wants=network-online.target

   [Service]
   Type=simple
   User=deploy
   Group=deploy
   WorkingDirectory=/home/deploy
   Environment=HOME=/home/deploy
   ExecStart=/home/deploy/gitee-go-runner start -t <AGENT_UUID> -u https://server-agent.gitee.com/gitee_sa_server -l info -g -c 10
   Restart=always
   RestartSec=5
   LimitNOFILE=65536

   [Install]
   WantedBy=multi-user.target
   EOF
   sudo systemctl daemon-reload
   sudo systemctl enable --now gitee-go-runner.service
   ```

   启用前先停掉手动启动的同 token 进程，避免重复注册：
   `pgrep -af /home/deploy/gitee-go-runner` 找到后 `kill <PID>`。
5. 验证：`systemctl status gitee-go-runner.service` 为 active (running)，
   `tail ~deploy/.agent/<AGENT_UUID>.log` 能看到 `heartbeat sent successfully`；
   Gitee Go 主机管理里主机状态为「健康」。
   注意：主机 agent 用 `/bin/sh`（Ubuntu 上是 dash）执行 `shell@agent` 的 `script`，
   脚本需保持 POSIX sh 兼容（不要用 `set -o pipefail`、`[[ ]]` 等 bash 语法）；需要 bash 时在脚本里显式 `bash <file>`。
6. 回到流水线编辑器，确认「服务器仲裁与部署」步骤的「执行主机组」选中 `triagedeck-deploy` 并保存；
   或直接改 `.workflow/MasterPipeline.yml` 的 `deploy_server` 步骤：
   ```yaml
   hostGroupID:
     ID: triagedeck-deploy
     hostID:
       - <AGENT_UUID>
   ```

### 3.2 腾讯云 TCR 个人版

1. 登录腾讯云控制台 →「容器镜像服务 TCR → 个人版」，开通服务。
2. 创建命名空间 `<TCR_NAMESPACE>` 与镜像仓库 `triagedeck`（公有/私有均可；公有可匿名拉取，私有需在服务器登录）。
3. 记录 registry 域名、账号 ID、访问凭证密码：Gitee Go 推送用「凭证管理」的 Docker Registry 凭据（见 §3.1），GitHub 备用发布用 Actions Secrets 的 `TCR_*`。
4. 服务器需要拉取 650MB 镜像；建议确认服务器与 TCR 地域/网络路径（同云优先内网）。若仓库为私有，**在服务器上以部署用户（如 `deploy`，不是 root/ubuntu）执行**：

   ```bash
   sudo -iu deploy
   docker login <TCR_REGISTRY> --username=<TCR_USERNAME>
   chmod 700 ~/.docker && chmod 600 ~/.docker/config.json
   ```

   凭据保存在部署用户的 `~/.docker/config.json`；因为 `deploy-server.sh` 也以该用户执行 `docker pull`，换用户登录会导致拉取仍提示无权限。
   服务器 `/opt/triagedeck/.env` 只需要 `TRIAGEDECK_IMAGE_REPOSITORY=<TCR_REGISTRY>/<TCR_NAMESPACE>/triagedeck`，**不需要**在 `.env` 配置 `TCR_USERNAME`/`TCR_PASSWORD`。

### 3.3 服务器准备

1. 备份 `.env`，更新镜像仓库为 TCR（`TRIAGEDECK_IMAGE_REPOSITORY` 现在必填）：

   ```bash
   cd /opt/triagedeck
   cp -p .env ".env.bak.$(date -u +%Y%m%dT%H%M%SZ)"
   # 手工编辑 .env，设置：
   # TRIAGEDECK_IMAGE_REPOSITORY=<TCR_REGISTRY>/<TCR_NAMESPACE>/triagedeck
   ```

2. 服务器 git 工作树把 `origin` 切到 Gitee，GitHub 保留为 `github` 备用：

   ```bash
   cd /opt/triagedeck
   git remote -v
   git remote rename origin github 2>/dev/null || true
   git remote add origin https://gitee.com/altitude2021/TriageDeck.git
   git fetch origin
   git branch --set-upstream-to=origin/main main
   ```

3. 确认服务器目录权限：`/opt/triagedeck` 与 `/opt/triagedeck/keycloak` 对部署用户可写；部署用户非 root、属 `docker` 组。`triagedeck-deploy` 会在 `/opt/triagedeck/.deploy.lock` 加锁。
4. 防火墙：服务器 UFW 已允许 SSH；若 Gitee Go agent 在服务器本地运行无需额外放行；若改用 Gitee Go 云端 SSH 部署，再按 Gitee 出口网段放行 22 端口。

### 3.4 本地仓库准备

```bash
git remote -v
git remote rename origin github
git remote add origin https://gitee.com/altitude2021/TriageDeck.git
git fetch origin
git branch --set-upstream-to=origin/main main
```

### 3.5 GitHub 备用配置

1. GitHub 仓库 `kuiwa/TriageDeck` → Settings → Secrets and variables → Actions 添加：

   | Secret | 用途 |
   |---|---|
   | `TCR_REGISTRY` / `TCR_NAMESPACE` / `TCR_USERNAME` / `TCR_PASSWORD` | 推 TCR（与 Gitee Go 相同仓库） |
   | `DEPLOY_HOST` / `DEPLOY_USER` / `DEPLOY_PORT` / `DEPLOY_SSH_PRIVATE_KEY` / `DEPLOY_KNOWN_HOSTS` | 已有 SSH 部署凭据 |
   | `GITEE_REPO_URL`（可选） | Gitee 仓库改为私有时的只读地址（含凭据），当前公共仓库无需设置 |

2. `.github/workflows/cd.yml`（ADR-0084）：`workflow_run` 监听 `CI` 在 `main` 成功，`workflow_dispatch` 可手动触发；推 GHCR 后直接调用 `deploy-server.sh`（不经过校验 Gitee 权威 SHA 的 `triagedeck-deploy`）。服务器 `.env` 使用 `TRIAGEDECK_IMAGE_REPOSITORY=ghcr.dockerproxy.net/kuiwa/triagedeck`、`TRIAGEDECK_CANONICAL_REGISTRY=ghcr.io`。
3. `.github/workflows/sync-from-gitee.yml`（ADR-0083）：用 Gitee `main` 的内容在 GitHub `main` 上生成同步提交 → 推送 `sync/gitee-main-*` 分支并创建 PR（`GITHUB_TOKEN` 创建的 PR 不会触发 `pull_request` 工作流，因此显式 `workflow_dispatch` 触发 `ci.yml`）→ 等待分支 `test` 检查通过 → squash merge PR → 删除分支。合并产生的 main push 会自动触发 `ci.yml`，CI 成功后由 `cd.yml` 的 `workflow_run` 自动部署；同步工作流不再手动 dispatch CD。
3. 手动触发 `Sync main from Gitee` 的 `deploy` 输入已废弃（保留兼容）；Gitee 推送进入 GitHub 后，CI 与 CD 均由 push 链路自动触发，不需要手动触发 CD。
4. GitHub 仓库 Actions 权限：`sync-from-gitee.yml` 声明 `permissions: contents: write, pull-requests: write, actions: write, checks: read`；若组织策略限制，需在仓库设置允许 workflow 写入与创建 PR。
5. GitHub `main` 的保护规则（ruleset `protect-default`）要求 PR + `test` 检查且只允许 squash merge；同步流程按该规则走 PR 而非直接推 `main`。2026-12-17 曾因 PR #109 squash merge 导致两边历史分叉，已用同步提交对齐内容（ADR-0083）。
5. 首次启用：GitHub 定时/手动同步与手动 `cd.yml` 都要求对应 workflow 文件已经位于 GitHub 默认分支 `main`。因此首次需要先把本分支（含 `.github/workflows/sync-from-gitee.yml`、`cd.yml`）合并/推送到 GitHub `main`，或至少先推送一次包含这两个文件的 `main`；之后由定时任务接管。

## 4. 额度耗尽/故障切换

1. Gitee Go 额度用完（控制台显示耗尽或流水线因额度失败）：
   - 在 Gitee Go 控制台停用 `master-pipeline` 自动触发；
   - 在 GitHub Actions 手动执行 `Sync main from Gitee`（如定时同步尚未拉到最新 `main`）；合并后的 main push 会自动触发 CI 与 CD；
   - 合并到 GitHub `main` 后 CI 成功率会自动触发 CD（`workflow_run`），无需额外手动步骤；
   - 观察 `test → publish → deploy` 全绿，确认服务器健康。
2. 下月 Gitee 额度恢复：重新启用 Gitee Go 自动触发；GitHub `cd.yml` 仍会随 GitHub main push 的 CI 自动运行，若不想重复部署需停用 GitHub 同步/CD。
3. 若 `sync-from-gitee` 同步失败：看 workflow 日志中 PR 创建、CI 检查或 merge 哪一步失败；内容冲突或合并失败时先本地对齐 `main` 再重跑。
4. 若 GitHub 故障/不可用：日常 Gitee Go 主链路不受影响；仅备用通道暂时不可用。

## 5. 服务器部署仲裁（triagedeck-deploy）

CI 统一调用：

```bash
bash /tmp/triagedeck-deploy-<sha>/triagedeck-deploy <sha> /tmp/triagedeck-deploy-<sha>
```

逻辑：

1. 校验 40 位 commit SHA 与 `/tmp/triagedeck-deploy-<sha>` 暂存目录；
2. `flock /opt/triagedeck/.deploy.lock` 串行；
3. `git ls-remote <Gitee> refs/heads/main` 获取权威 SHA：目标不是最新 main → `exit 0` 跳过（防降级/防旧流水线）；Gitee 不可达默认告警放行，`TRIAGEDECK_REQUIRE_AUTHORITY=1` 可改为失败；
4. 读取 `/opt/triagedeck/.env` 的 `TRIAGEDECK_IMAGE_TAG`：相同 → `exit 0`（已部署/防重复）；
5. 转调 `deploy-server.sh`（保留快照、健康检查、自动回滚）。

`deploy-server.sh` 已参数化镜像仓库 digest 校验：`TRIAGEDECK_CANONICAL_REGISTRY` 默认为空（TCR 直连不做跨仓库比对）；如仍使用 GHCR 代理，可在服务器 `.env` 设置 `TRIAGEDECK_CANONICAL_REGISTRY=ghcr.io`。

## 6. 验证清单

- 本地 `bash -n scripts/*.sh`、`./scripts/check-dockerfile-modules.sh`、`./gradlew test --no-daemon`、`cd frontend && npm ci && npm run build`。
- Gitee Go 手动执行一次：记录耗时/核分、TCR 推送耗时、镜像大小。
- 服务器从 TCR 拉取并部署：`docker compose -f compose.server.yml ps` 健康；
  `curl -fsS https://app.kevivian.com/actuator/health` 为 UP；OIDC issuer 一致。
- GitHub 备用：手动触发 `sync-from-gitee` 确认 GitHub `main` 与 Gitee 一致且未触发其他 workflow；手动触发 `cd.yml` 全绿。
- 防重复：同一 SHA 连续触发两次，第二次不重启容器；旧 SHA 被 `triagedeck-deploy` 跳过。
- 回滚：模拟部署失败，验证 `deploy-server.sh` 恢复旧镜像与 Compose 配置。
