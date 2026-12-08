# 分支推送 + PR + Automerge

> 适用：本仓库（`kuiwa/TriageDeck`）。目标是把「直接 push main」改成「feature 分支 → PR → CI → squash 合并」，
> 并让低风险改动可以通过 `automerge` 标签自动合并。

## 1. 为什么不能只加一个 workflow

Auto-merge 只等待 **ruleset 标记为必需** 的检查。如果没配必需检查，`gh pr merge --auto` 会立刻合并，等于跳过 CI。
所以必须按下面顺序配置：**先 ruleset/必需检查，后开 auto-merge**。

另外本仓库的 CD 在 `main` 的 CI 成功后自动发布并部署。合并即上线，`automerge` 标签等于「允许直接发布」。

## 2. 仓库内改动（已入库）

| 文件 | 作用 |
|---|---|
| `.github/workflows/ci.yml` | PR 也构建前端；加 concurrency 取消过期运行；job 名仍为 `test` |
| `.github/workflows/automerge.yml` | 打 `automerge` 标签的同仓库非 draft PR 自动开启 squash auto-merge |
| `.github/pull_request_template.md` | 任务号、验收、回滚点、CD 风险 |
| `scripts/open-pr.sh` | 推送分支 + 建 PR + 可选 `--auto` |
| `scripts/apply-github-settings.sh` | 幂等应用仓库设置与 ruleset（需 admin 权限，支持 `--dry-run`） |

CD 未改动（`deploy_gate=keep`）。

## 3. 服务端设置（必须由 admin 执行）

以下二选一。

### 3.1 脚本（推荐）

```bash
brew install gh
gh auth login -s repo,admin:org   # 或具备 Administration: write 的 PAT

./scripts/apply-github-settings.sh --dry-run   # 先看请求体
./scripts/apply-github-settings.sh
```

脚本做的事：

1. `PATCH /repos/:owner/:repo`：`allow_auto_merge=true`、squash-only、`delete_branch_on_merge=true`。
2. 启用 `protect-default` ruleset（`enforcement=active`），规则：
   - `deletion`、`non_fast_forward`
   - `pull_request`：必需 PR、approvals=0（solo 可自合）、dismiss stale、解决会话、仅允许 squash
   - `required_status_checks`：上下文 `test`、`strict`（分支必须最新）

### 3.2 手工 UI

1. **Settings → Rules → Rulesets → `protect-default`**
   - Enforcement status 改为 **Active**
   - 勾选 Require a pull request before merging；Required approvals 填 `0`；勾选 Dismiss stale pull request approvals、Require conversation resolution
   - 勾选 Require status checks to pass；添加 `test`；勾选 Require branches to be up to date
   - 保留 Block force pushes、Restrict deletions
   - Merge methods 只留 Squash
2. **Settings → General → Pull Requests**
   - 勾选 Allow auto-merge、Allow squash merging、Automatically delete head branches
   - 取消 Allow merge commits、Allow rebase merging

> 顺序很重要：第 1 步完成后再做第 2 步的 Allow auto-merge。

### 3.3 验收

```bash
gh api repos/kuiwa/TriageDeck --jq '{allow_auto_merge, allow_squash_merge, delete_branch_on_merge}'
gh api repos/kuiwa/TriageDeck/rulesets --jq '.[] | {id, name, enforcement}'
gh api repos/kuiwa/TriageDeck/rulesets/<id> --jq '.rules[] | {type, parameters}'
```

期望：`allow_auto_merge=true`、`enforcement=active`、`required_status_checks.required_status_checks[].context == "test"`。

## 4. 日常流程

```bash
git switch -c feature/weather-x
# ... 改动、本地验证、提交 ...
./scripts/open-pr.sh --auto        # 推送 + 建 PR + 打 automerge 标签 + 开 auto-merge
gh pr checks --watch               # 观察必需检查
```

不需要自动合并时：

```bash
./scripts/open-pr.sh --no-label
# 或取消已开启的 auto-merge
gh pr merge <number> --disable-auto
```

合并方式固定 squash，PR 标题建议保持 `Txx(module): 摘要`，便于追溯。

## 5. 限制与排障

| 现象 | 原因 / 处理 |
|---|---|
| PR 打标签后立刻合并，CI 还没跑完 | ruleset 没把 `test` 设为必需检查。先修 ruleset，再重新开启 |
| `gh pr merge --auto` 报 `Auto merge is not allowed` | 仓库未开启 Allow auto-merge（§3.2 第 2 步） |
| 工作流没触发 | 只对**同仓库**分支生效；fork PR 不参与。检查 head repo 与标签 |
| 分支落后导致检查不满足 | ruleset 开了 strict；`gh pr update-branch <number>` 或本地 rebase 后重推 |
| 撤掉 `automerge` 标签还在自动合并 | 标签只是触发器；需 `gh pr merge <number> --disable-auto` |
| 前端检查缺失 | 旧版 CI 只在 main 构建前端；本仓库已改为所有 PR 构建 |
| 合并后生产直接更新 | 预期行为：CD 监听 main 的 CI 成功并自动部署。如需停机窗口，先不要合并或临时禁用 CD |

## 6. 回滚

- 关闭所有自动合并：`Settings → Rules → protect-default` 改为 Disabled；或 `gh api -X PUT repos/:owner/:repo/rulesets/<id>` 传 `enforcement=disabled`。
- 关闭单个 PR：`gh pr merge <number> --disable-auto`。
- 回滚 workflow：删除 `.github/workflows/automerge.yml` 即可，不影响 CI/CD。
- 恢复直接 push：禁用 ruleset；但这会重新允许绕过 PR，不建议长期使用。

## 7. 相关

- ADR：[`docs/adr/0030-branch-pr-automerge.md`](../adr/0030-branch-pr-automerge.md)
- CD 说明：[`docs/ops/cd-deployment.md`](./cd-deployment.md)
