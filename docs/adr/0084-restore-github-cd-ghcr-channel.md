# ADR-0084 GitHub CD 备用通道恢复 GHCR 镜像与旧版快速部署

- 状态：已实施
- 日期：2026-12-17
- 影响：`.github/workflows/cd.yml`、`.github/workflows/ci.yml`、`compose.server.yml`、`scripts/deploy-server.sh`、服务器 `/opt/triagedeck/.env`

## 背景

ADR-0072 将 GitHub 备用 CD 也改为推送腾讯云 TCR。实际运行中 GitHub Actions runner 位于海外，向 TCR 推送镜像层出现长时间无输出（`pushing layers` 卡住），几次 CD 均无法完成；而 6bcfd9c 版本（GHCR + `ghcr.dockerproxy.net` 代理）此前一次 CD 仅 1 分多钟，server 从代理拉取约 40 秒。

## 决策

1. **GitHub CD 恢复 GHCR 通道**（仅备用通道；Gitee Go 主链路仍推 TCR，不动 `MasterPipeline.yml` 与 `triagedeck-deploy`）：
   - `.github/workflows/cd.yml` 恢复 `workflow_run`（CI 在 main push 成功后自动触发）并保留 `workflow_dispatch` 手动触发；
   - 登录 `ghcr.io`，推送 `ghcr.io/<owner>/triagedeck:<sha>` 与 `:latest`，恢复 `scripts/cleanup-ghcr-images.sh` 清理旧版本；
   - 部署阶段照旧下发 `docker-compose.yml`、`compose.server.yml`、`scripts/deploy-server.sh` 并直接调用 `deploy-server.sh`（不经过会校验 Gitee 权威 SHA 的 `triagedeck-deploy`，避免 GitHub squash 提交被判定为旧提交）；
   - `publish`/`deploy` 增加 `timeout-minutes: 30`，避免异常挂起。
2. **镜像拉取配置恢复**：
   - `compose.server.yml` 的 `TRIAGEDECK_IMAGE_REPOSITORY` 默认值恢复为 `ghcr.dockerproxy.net/kuiwa/triagedeck`（仍可被 `.env` 覆盖）；
   - `scripts/deploy-server.sh` 的 `canonical_registry` 默认恢复为 `ghcr.io`（可用 `TRIAGEDECK_CANONICAL_REGISTRY` 覆盖）；代理拉取后仍用 `ghcr.io` manifest digest 校验并支持回退直连。
3. **CI 配置**：`ci.yml` 移除 TCR 占位 `TRIAGEDECK_IMAGE_REPOSITORY`（恢复默认镜像仓库即可通过 Compose 校验）。
4. **服务器 `/opt/triagedeck/.env`**：
   - 备份为 `.env.bak-20261217-ghcr`；
   - `TRIAGEDECK_IMAGE_REPOSITORY=ghcr.dockerproxy.net/kuiwa/triagedeck`；
   - 显式设置 `TRIAGEDECK_CANONICAL_REGISTRY=ghcr.io`；
   - `TRIAGEDECK_IMAGE_TAG` 保持当前运行版本，等下一次 CD 自动更新。

## 契约/代码改动清单

- `.github/workflows/cd.yml`：恢复 GHCR 推送、`workflow_run` 触发与 `deploy-server.sh` 部署；保留 `workflow_dispatch` 与超时。
- `.github/workflows/ci.yml`：移除 TCR 占位变量。
- `compose.server.yml`：默认镜像仓库改回 GHCR 代理。
- `scripts/deploy-server.sh`：`canonical_registry` 默认 `ghcr.io`。
- 服务器 `/opt/triagedeck/.env`：镜像仓库改为 GHCR 代理并加 canonical registry。
- 文档同步：`docs/ops/cd-deployment.md`、`docs/ops/git-hosting-failover.md`。

## 测试计划

- 本地：`bash -n scripts/deploy-server.sh`、`./gradlew test --no-daemon`（local-pipeline-test）、`docker compose -f compose.server.yml config --quiet`。
- 推送 GitHub 并通过 PR 合入 main：确认 CI 成功自动触发 CD，`publish` 快速完成并推送 GHCR，`deploy` 通过镜像代理拉取并健康检查通过。
- 线上健康检查 `https://app.kevivian.com/actuator/health` 为 UP。

## 替代方案

- 继续用 GitHub CD 推 TCR：跨境推层卡住无法稳定完成；不采用。
- GitHub CD 通过 Gitee `triagedeck-deploy` 仲裁：GitHub squash 提交与 Gitee 权威 SHA 不同，会被跳过；不采用。

## 后果

- 正面：GitHub 备用 CD 恢复为原先 1~2 分钟级快速通道；Gitee Go 主链路保持 TCR 不受影响；代理仍做 digest 校验，安全性与旧版一致。
- 负面：仓库同时保留两套镜像仓库配置（Gitee Go→TCR，GitHub CD→GHCR），文档需明确区分。

## 提交记录

- commit-id：`29258c7`（Gitee）；GitHub 合入记录见 PR
- 提交信息：`fix(cd): GitHub 备用 CD 恢复 GHCR 镜像通道与快速部署`
