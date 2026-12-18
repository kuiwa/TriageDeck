---
name: github-ci-cd-release
description: 把本地改动提交并推送到 GitHub、创建/更新 PR、等待 CI 检查、合并、触发并监控 GitHub CD 直到部署成功。当需要发布 GitHub main、Gitee Go 额度不足改用 GitHub CD、或排查 GitHub PR/CI/CD 状态时使用。
---

# GitHub 提交、推送、CI/CD 监控

目标：把当前改动按 GitHub 保护分支规则发布到 `main` 并完成部署，全程可监控、可重试。
主仓库是 Gitee（`origin`）；GitHub 是备用发布通道（`github=https://github.com/kuiwa/TriageDeck.git`）。
**GitHub `main` 受保护，不能直接 push**，必须走分支 + PR + 合并。

## 0. 凭据与安全

- GitHub Token：优先环境变量 `GITHUB_TOKEN`；没有则读仓库根 `.env` 的 `GITHUB_TOKEN=`。
- **禁止**把 Token 贴到聊天、文档、提交、日志里，也不要把 `.env` 加入版本库。
- API 请求头：`Authorization: Bearer <token>`、`Accept: application/vnd.github+json`。

## 1. 提交流程

**推送前先运行 `local-pipeline-test` skill 本地测试通过**（`python3 .github/skills/local-pipeline-test/scripts/run_master_pipeline_test.py`），失败不得推送。

```bash
git fetch github main
git switch -c feat/<任务短名>          # 基于最新 github/main（或先 rebase）
# 只 add 本次任务涉及文件，不要带上无关改动
git add <files...>
git commit -m "<T编号>(learn): <简述> [ai-generated]

Co-authored-by: Copilot <223556219+Copilot@users.noreply.github.com>"
git push github feat/<任务短名>
```

- 一个任务一个 commit；同一批次任务只推一次，减少 CI/CD 次数。
- 推送失败可重试；`main` 保护规则拒绝直推是正常的，改推到功能分支。

## 2. 创建 PR 并等待 CI

优先用自带脚本（自动读取 Token、不打印）：

```bash
# 创建（或复用已有）PR
python3 .github/skills/github-ci-cd-release/scripts/github_release.py ensure-pr \
  --branch feat/<任务短名> \
  --title "T159(learn): 试卷复原阶段 1" \
  --body "改动说明与验证结果"

# 等待该分支的 CI 检查全部完成（成功退出 0；失败退出 1 并打印失败信息）
python3 .github/skills/github-ci-cd-release/scripts/github_release.py wait-checks \
  --branch feat/<任务短名>
```

- 也可以在 GitHub 网页/Actions 查看：`https://github.com/kuiwa/TriageDeck/actions`。
- CI 由 `.github/workflows/ci.yml` 在 `push main` / `pull_request` / `workflow_dispatch` 时触发。
- 检查失败：看失败日志、本地复现、修复后再 commit + push，重复本步骤直到检查成功。

## 3. 合并 PR

检查全部通过后合并（脚本默认 squash merge，并删除远端分支）：

```bash
python3 .github/skills/github-ci-cd-release/scripts/github_release.py merge \
  --branch feat/<任务短名> \
  --title "T159(learn): 试卷复原阶段 1"
```

合并前确认：PR 可合并、无冲突、必需检查通过。合并会更新 `github/main`。

## 4. 触发并监控 GitHub CD

`.github/workflows/cd.yml` 在 `main` 的 push CI（`ci.yml`）成功后通过 `workflow_run` 自动运行；`workflow_dispatch` 仅用于手动重发。Gitee 推送同步到 GitHub 后不再手动 dispatch CD，避免一次推送部署两次。

```bash
# 触发 CD（默认 ref=main）
python3 .github/skills/github-ci-cd-release/scripts/github_release.py trigger-cd --ref main

# 监控最新一次 CD 运行直到完成（成功退出 0；失败退出 1）
python3 .github/skills/github-ci-cd-release/scripts/github_release.py wait-run \
  --workflow cd.yml

# 失败时看失败 job/step 摘要
python3 .github/skills/github-ci-cd-release/scripts/github_release.py wait-run \
  --workflow cd.yml --run-id <id> --log-failed
```

- 脚本按 job 展示状态；失败时用 `--log-failed` 查看失败步骤。
- CD 失败或部署失败：修复后重新提交、推送、PR、合并、触发 CD，直到成功。
- 监控时若 GitHub 连接失败：可 SSH 服务器核对当前运行容器镜像 tag 是否为本次提交 SHA：
  `ssh -i ~/.ssh/id_ed25519 deploy@1.15.146.245 'docker ps --format "{{.Names}} {{.Image}}"; grep ^TRIAGEDECK_IMAGE_TAG= /opt/triagedeck/.env'`
  镜像匹配说明已部署成功；同时 `curl -fsS https://app.kevivian.com/actuator/health` 应返回 `{"status":"UP"}`。
- 若只有文档/skill 改动，同样走上述流程，但可按需确认是否需要触发 CD 部署。

## 5. 部署后验证

- 等待 CD 的 `deploy` job 成功。
- 健康检查：`curl -fsS https://app.kevivian.com/actuator/health` 返回 `{"status":"UP"}`。
- 对本次改动涉及的功能做一次冒烟验证；发现 bug 则修复并重新走完整流程。

## 6. Gitee 主通道

- 日常仍推送 `origin main`，推送后按 `gitee-pipeline-monitor` skill 监控 Gitee Go。
- 当 Gitee Go 返回「构建时长余额不足，无法触发构建」等无法自动恢复的错误时，改用本 skill 的 GitHub PR + GitHub CD 流程作为备用发布。

## 7. 常见问题

| 现象 | 处理 |
|---|---|
| `push main` 被拒：Changes must be made through a pull request / Required status check "test" | 改推功能分支并创建 PR，等待检查通过后 merge |
| PR 检查一直 queued | 确认分支已推送、CI workflow 启用；稍后重试 `wait-checks` |
| merge 返回 405/冲突 | 将功能分支 rebase 到最新 `github/main`，重新推送并等待检查 |
| CD 没自动运行 | 正常：`cd.yml` 仅 `workflow_dispatch`，用 `trigger-cd` 手动触发 |
| `trigger-cd` 返回 204 但查不到 run | 等几秒再查；确认无并发限制阻塞（`concurrency: production-deploy-github`） |
| CD 失败 | 用 `wait-run --log-failed` 看失败 job/step；修复后重新提交/推送/合并/触发 |
