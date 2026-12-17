# ADR-0072 国内托管迁移：Gitee 主仓、Gitee Go、TCR 与双 CI/CD 备用链路

- 状态：已实施（仓库侧，云端前置待配置）
- 日期：2026-12-16
- 影响：`.github/workflows/{ci,cd,sync-from-gitee}.yml`、`.workflow/MasterPipeline.yml`、
  `scripts/{deploy-server.sh,triagedeck-deploy,git-push.sh,sync-server-repo.sh}`、
  `compose.server.yml`、`docs/ops/*`、`docs/00-index.md`、`docs/ai-log/T35.md`
- 依赖：ADR-0027（部署原子替换）、ADR-0030（公网入口加固）、T35 评估（`t35-git-hosting-failover` 分支）

## 背景

本机到 `github.com` 的 git 传输长期不稳定，且服务器从 GHCR 拉取镜像受 GitHub 容器 CDN 影响。
需要将日常代码托管与发布主链路切到国内免费平台，同时保留自动测试、镜像构建、SSH 自动部署能力。
用户已有 Gitee 公共仓库 `https://gitee.com/altitude2021/TriageDeck.git`，尚未配置 Gitee Go 与 TCR。

需求：

1. 平时使用 Gitee 主仓与 Gitee Go 自动发布；
2. Gitee Go 免费额度用完时可切换到 GitHub Actions 备用发布；
3. 两套 CI/CD 都保留在仓库，同步/推送不能造成重复部署或旧提交覆盖新版本；
4. 全流程使用免费额度，不新增业务依赖、不改 DDL 与接口契约。

## 决策

1. **代码主仓**：本地 `origin` 指向 Gitee，默认只推送 Gitee；GitHub 保留为 `github` 备用远端。
2. **镜像仓库**：统一改为腾讯云 TCR 个人版（Gitee 不提供 OCI 镜像托管）。镜像命名为
   `<TCR_REGISTRY>/<TCR_NAMESPACE>/triagedeck:<40位commit-sha>`；服务器只从 TCR 拉取。
   `deploy-server.sh` 的 `canonical_registry` 改为可选环境变量 `TRIAGEDECK_CANONICAL_REGISTRY`，
   TCR 直连时不设置，从而跳过 GHCR 镜像代理 digest 比对与回退。
3. **日常发布（Gitee Go）**：`.workflow/MasterPipeline.yml` 仅在 `main` push 触发：
   JDK 21 执行 `./gradlew test --no-daemon` → `build@docker` 构建并推送 TCR →
   `shell@agent` 在服务器主机组执行 `triagedeck-deploy` 与 `deploy-server.sh`。
4. **备用发布（GitHub Actions）**：`.github/workflows/cd.yml` 改为仅 `workflow_dispatch` 手动触发，
   测试复用 `ci.yml`（增加 `workflow_call` / `workflow_dispatch`），构建并推送同一个 TCR，
   通过 SSH 下发文件并调用同一个 `triagedeck-deploy`。不再监听 `workflow_run`，也不推 GHCR。
5. **Gitee → GitHub 自动同步**：GitHub.com 无原生从 Gitee 自动 pull 的能力，新增
   `.github/workflows/sync-from-gitee.yml` 定时（30 分钟）/手动同步 `main`：
   `fetch gitee main` 后仅允许 fast-forward，再使用 `GITHUB_TOKEN` 推送 GitHub `main`。
   根据 GitHub 官方行为，`GITHUB_TOKEN` 触发的 push 不会创建新的 workflow run，因此不会触发
   GitHub CI/CD，天然避免同步导致的重复部署。
6. **服务器侧仲裁**：新增 `scripts/triagedeck-deploy`，入口参数为 `<sha> <stage_dir>`：
   - `flock /opt/triagedeck/.deploy.lock` 串行；
   - `git ls-remote <Gitee> refs/heads/main` 获取权威 main SHA，旧提交直接 `exit 0`；
     默认 Gitee 不可达时告警放行（可设 `TRIAGEDECK_REQUIRE_AUTHORITY=1` 严格失败）；
   - 读取 `.env` 的 `TRIAGEDECK_IMAGE_TAG`，相同则 no-op；
   - 否则 `exec deploy-server.sh`，保留既有快照、健康检查与自动回滚。
7. **额度切换**：Gitee Go 额度耗尽时在控制台停用其自动触发 → 手动执行 `sync-from-gitee`（如需要）
   → 手动执行 GitHub `cd.yml`；下月额度恢复后重新启用 Gitee Go。GitHub `cd.yml` 始终保持手动，
   不会自动重复部署。
8. **Compose 配置**：`compose.server.yml` 的 `TRIAGEDECK_IMAGE_REPOSITORY` 改为必填环境变量，
   防止服务器继续静默使用旧 GHCR 地址。

## 契约/代码改动清单

| 文件 | 改动 |
|---|---|
| `scripts/deploy-server.sh` | `canonical_registry` 可配置（默认空）；空/TCR 直连时跳过跨仓库 digest 与回退；清理 staged `triagedeck-deploy` |
| `scripts/triagedeck-deploy` | 新增服务器侧仲裁脚本（flock + Gitee 权威 SHA + `.env` tag） |
| `compose.server.yml` | `TRIAGEDECK_IMAGE_REPOSITORY` 必填；注释改为 TCR/双 CI/CD |
| `.workflow/MasterPipeline.yml` | 新增 Gitee Go 流水线：测试、构建推 TCR、服务器部署 |
| `.github/workflows/ci.yml` | 增加 `workflow_call` / `workflow_dispatch` 供 `cd.yml` 复用；Compose 校验补充 TCR 仓库占位环境变量 |
| `.github/workflows/cd.yml` | 改为 `workflow_dispatch` 手动备用发布，推 TCR，调用 `triagedeck-deploy`；移除 GHCR 与自动触发 |
| `.github/workflows/sync-from-gitee.yml` | 新增 Gitee → GitHub `main` 快进同步（cron + 手动，`GITHUB_TOKEN`） |
| `scripts/git-push.sh` | 文档/提示改为 Gitee 主仓；新增 `--all`（推 Gitee 后尽力推 github 备用） |
| `scripts/sync-server-repo.sh` | 注释明确 origin 指向 Gitee |
| `scripts/cleanup-ghcr-images.sh` | 保留为历史/手动备用脚本，不再被 CD 调用 |
| `docs/ops/git-hosting-failover.md` | 更新为最终双 CI/CD、TCR、同步与切换方案及前置步骤 |
| `docs/ops/cd-deployment.md` 等 | 更新镜像仓库、CD 触发方式、配置与排查说明 |
| `docs/ai-log/T35.md` | 记录本任务输入/返工/验证 |

无 DDL、无接口字段、无依赖、无业务代码改动。

## 测试计划

1. 静态检查：`bash -n` 检查修改脚本；`./scripts/check-dockerfile-modules.sh`；
   `docker compose` 配置校验（含 `TRIAGEDECK_IMAGE_REPOSITORY`）。
2. 仓库测试：`./gradlew test --no-daemon`；前端 `npm ci && npm run build`。
3. 仲裁脚本本地仿真（不部署）：指向临时 deploy_dir 与临时 stage，验证旧 SHA 跳过、已部署 SHA 跳过、
   并发只执行一次；`deploy-server.sh` 现有逻辑回归。
4. GitHub Actions 侧：验证 `cd.yml` 仅 `workflow_dispatch`；验证 `sync-from-gitee` 同步后不触发其他 workflow；
   YAML 语法/表达式检查。
5. 云端实测（待用户配置 Gitee Go/TCR/GitHub Secrets 后执行）：
   - Gitee Go 手动跑一次完整流水线，记录耗时/额度消耗与 TCR 推送耗时；
   - 服务器从 TCR 拉取 650MB 镜像并部署，健康检查与 OIDC issuer 通过；
   - 手动触发 GitHub `cd.yml` 验证备用链路；
   - 同一 SHA 重复/并发触发只部署一次，旧 SHA 被拒绝；
   - 模拟部署失败验证 `deploy-server.sh` 自动回滚。

## 替代方案

1. **Gitee 仅做 GitHub 被动镜像**：不满足 GitHub 故障时自动发布；已否决。
2. **整体迁 Gitee + Gitee Go 承担所有构建**：免费额度有限且 Gitee 无镜像仓库，仍需 TCR；因此保留 GitHub 备用。
3. **GitHub 原生 pull mirror**：github.com 不提供从 Gitee 自动拉取；仅支持手动 mirror push / 一次性导入；
   因此用 Actions 定时同步。
4. **Gitee 仓库镜像 Push 到 GitHub**：帮助页标注功能限时开放至 2022-08-31、最短 5 分钟、不支持 LFS，
   且 PAT 推送会触发 GitHub workflows；仅作为备选，需实测可用性。
5. **自建 Gitea/Forgejo**：需额外机器，不满足纯免费/现机资源约束。

## 后果

**正面**

- 日常发布不再依赖 GitHub git 传输、GitHub Actions 与 GHCR。
- Gitee Go 额度耗尽时可通过 GitHub Actions 备用发布继续交付。
- 双 CI/CD 不自动重复部署；服务器侧仲裁与既有回滚逻辑保留。
- 服务器镜像来源统一为 TCR，减少拉取挂死问题。

**负面 / 待确认**

- Gitee Go 控制台是否支持 JDK 21 需实测；若不支持，需改用支持 JDK 21 的构建方式或依赖 GitHub 备用流水线。
- Gitee Go 的 `shell@agent` 需要在控制台配置主机组并添加服务器（部署用户需非 root 且有 Docker 权限）。
- TCR 个人版为共享服务、不承诺 SLA，中国大陆仅广州地域部署；免费额度以控制台为准。
- GitHub Actions 定时同步可能有延迟；切换发布前需手动触发同步确认 GitHub `main` 与 Gitee 一致。
- 仓库公开时 GitHub 标准 runner 免费；若未来私有化需重新评估 2000 分钟/月额度。

## 提交记录

- 仓库侧改动：`d0d5a3a0eabc516a9bc28cbda392237f7ebc2cbc` — `T35(gitee): 国内托管与双 CI/CD 备用链路`。
- 云端配置补齐记录（2026-12-16 ~ 2026-12-17）：
  - `7336afa` — `fix(ops): Gitee Go 推 TCR 改用凭据模式`：`build@docker` 改为凭据模式并更新凭据/排障文档。
  - `cea13f4` — `docs(ops): 补充 Gitee Go 主机组 agent 安装与 systemd 托管`：主机组 `triagedeck-deploy`、agent 安装重连命令、systemd 自启。
  - `78cc57a`、`b135d09` — `fix(ops): 修正 shell@agent 主机组 YAML 结构为 hostGroupID 映射`：`hostGroupID.ID` + `hostGroupID.hostID` 绑定主机组与主机。
  - `3e1f61c` — `fix(ops): shell@agent 部署脚本改为 POSIX sh 兼容`：主机 agent 使用 `/bin/sh` 执行脚本。
- 线上验证（2026-12-17）：Gitee Go 流水线 #28（提交 `3e1f61c`）测试、镜像推送 TCR、服务器部署全部成功；服务器 `TRIAGEDECK_IMAGE_TAG=3e1f61c...`，`triagedeck-app-1` healthy，`https://app.kevivian.com/actuator/health` 返回 `{"status":"UP"}`；`gitee-go-runner.service` 通过 systemd 托管并开机自启。
