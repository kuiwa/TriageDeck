# ADR-0083 Gitee→GitHub 同步改为 PR+squash 并触发 GitHub CI/CD

- 状态：已实施
- 日期：2026-12-17
- 影响：`.github/workflows/sync-from-gitee.yml`、GitHub `main` 历史对齐、`AGENTS.md`、`docs/ops/git-hosting-failover.md`、`docs/ops/cd-deployment.md`

## 背景

- 日常以 Gitee `main` 为准；GitHub 为备用发布通道。
- PR #109 以 squash merge 进入 GitHub `main`（`0db40ce`），而 Gitee 保留原提交 `6fa64a2`，两边历史分叉；原 `sync-from-gitee.yml` 的 fast-forward 校验失败。
- GitHub `main` 受 ruleset `protect-default` 保护：必须走 PR、必需检查 `test`、仅允许 squash merge；无法直接推送或强推。
- 由 `GITHUB_TOKEN` 推送/创建 PR 不会自动触发其他 workflow；原同步完成后也不会触发 CI/CD。

## 决策

1. **内容对齐**：用一次 PR（#112）以 Gitee `main` 内容为准 squash 合入 GitHub `main`（`f5defd1`），后续不再要求提交图 fast-forward。
2. **同步工作流改造**：`sync-from-gitee.yml`
   - 拉取 Gitee `main`，若内容与 GitHub `main` 一致则跳过；
   - 否则在 GitHub `main` 上生成一个内容等于 Gitee `main` 的同步提交，推送到 `sync/gitee-main-*` 分支并创建 PR；
   - 显式 dispatch `ci.yml` 到该分支，轮询该提交的 `test` 检查直到通过（PR 事件产生的 `action_required` 运行会被自动审批）；失败则保留 PR 并失败退出；
   - squash merge PR 并删除分支；
   - 显式 dispatch `main` 的 `ci.yml`；
   - `workflow_dispatch` 输入 `deploy=true` 时再 dispatch `cd.yml` 触发 GitHub CD；cron/默认 `deploy=false` 不自动部署，避免与 Gitee Go 重复。
3. **权限**：工作流声明 `contents: write`、`pull-requests: write`、`actions: write`、`checks: read`。
4. **使用方式**：推送 Gitee `main` 后，在 GitHub Actions 手动运行 `Sync main from Gitee`（需要部署时勾选 `deploy=true`），或等 cron（默认仅同步 + CI）。

## 契约/代码改动清单

- `.github/workflows/sync-from-gitee.yml`：改为 PR 同步 + 显式触发 CI/CD。
- `AGENTS.md`、`docs/ops/git-hosting-failover.md`、`docs/ops/cd-deployment.md`：更新同步与额度切换说明。
- GitHub 仓库设置：无需新增 Secret；沿用 `GITHUB_TOKEN`。

## 测试计划

- 推送一次 Gitee `main` 改动后手动触发 `Sync main from Gitee`：确认创建同步 PR、CI `test` 通过、squash merge、main CI 被 dispatch。
- 再手动触发 `Sync main from Gitee`（`deploy=true`）或 `CD`：确认 CD 运行并部署成功、健康端点 UP。

## 替代方案

- 修改 ruleset 允许 GitHub Actions 绕过/直接推送：GitHub 拒绝把 Actions integration 加入个人仓库 ruleset 的 bypass actors（422 validation failed）；且强推会破坏保护规则，不采用。
- 同步后不触发 CI/CD：仍需手工触发，不满足“同步后自动触发 GitHub CI/CD”的目标；不采用。

## 后果

- 正面：Gitee 仍是唯一主仓；GitHub 内容可自动（cron）或手动同步并通过 PR/检查/合并闭环；需要时可用 `deploy=true` 一步完成同步 + CI + CD。
- 负面：GitHub `main` 每次同步产生一个新的 squash 提交（与 Gitee 提交哈希不同）；PR 由 `GITHUB_TOKEN` 创建需显式 dispatch CI，且依赖仓库规则允许 Actions 创建/合并 PR；若规则要求人工审批（unattributed changes）可能需调整规则或人工合并。

## 提交记录

- commit-id：`cfcb2bd`、`cdeadd6`（Gitee）；GitHub 同步 PR #115/#116
- 提交信息：`ci(sync): Gitee→GitHub 同步改为 PR+squash 并触发 CI/CD`、`ci(sync): 同步 PR 自动审批 action_required CI 并等待全部检查完成`

## 2026-12-18 补充：移除重复触发

观察到每次 Gitee 推送后 GitHub 上会运行两次 CD（一次由 `github-actions[bot]` 的 `workflow_dispatch`、一次由 `kuiwa` 的 `workflow_run`）。原因是 `sync-from-gitee.yml` 在同步/合并后仍显式 dispatch `ci.yml` 与 `cd.yml`，而合并产生的 `main` push 已自动触发 CI，CI 成功后 `cd.yml` 的 `workflow_run` 又自动触发一次 CD。

决策：`sync-from-gitee.yml` 不再手动 dispatch CD（`deploy` 输入保留兼容但已废弃）；同步/合并后仅依赖 `main` push 触发的 CI 与 `workflow_run` 自动 CD，`synced=false` 且无 push CI 时才补触发 CI。Gitee 推送一次只产生一次 CD。

- 提交：见后续 commit（workflow 修复）
