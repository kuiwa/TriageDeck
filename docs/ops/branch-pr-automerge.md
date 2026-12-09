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
| `scripts/open-pr.sh` | 推送分支 + 建 PR + 可选 `--auto`（gh 或 curl + PAT 均可） |
| `scripts/apply-github-settings.sh` | 幂等应用仓库设置与 ruleset（需 admin 权限，支持 `--dry-run`） |
| `scripts/lib/github-api.sh` | 共用的 GitHub REST/GraphQL 调用与 token 解析 |

CD 未改动（`deploy_gate=keep`）。

## 3. 没有 `gh` 怎么办

三个路径，任选其一（脚本对三种都兼容）：

| 方式 | 适用 | 做法 |
|---|---|---|
| **便携版 `gh`** | 没有 Homebrew/管理员权限，但可以往 `~/bin` 写文件 | 从 <https://github.com/cli/cli/releases> 下载 `gh_*_macOS_arm64.zip`（或 `linux_amd64.tar.gz`），解压后把 `bin/gh` 放到 `~/bin`，`chmod +x`，把 `~/bin` 加进 `PATH`。无需 sudo |
| **PAT + curl**（无需任何安装） | 完全装不了东西 | 见 §3.1 选权限；`export GH_TOKEN=<token>` 或写入 `~/.config/triagedeck/github-token`（`chmod 600`）。脚本自动走 curl |
| **纯网页** | 一次性操作 | 见 §4.2 手工 UI；PR 也可在 `https://github.com/<owner>/<repo>/compare/main...<branch>` 创建 |

> 脚本解析 token 的顺序：`$GH_TOKEN` → `$GITHUB_TOKEN` → `gh auth token` → `~/.config/triagedeck/github-token`。
> token 只放在 `Authorization` 头里，不打印、不写日志；客户端不缓存。

### 3.1 PAT 权限怎么选

`apply-github-settings.sh` 要改**仓库设置**和 **ruleset**，属于 Administration 权限；只给 `repo` 内容权限会得到
`403 Resource not accessible by personal access token`。

**Fine-grained PAT**（Settings → Developer settings → Personal access tokens → Fine-grained tokens → Generate new token）

| 项 | 值 |
|---|---|
| Resource owner | `kuiwa` |
| Repository access | Only select repositories → `TriageDeck` |
| Repository permissions → **Administration** | **Read and write**（改设置 / ruleset 必需） |
| Repository permissions → Contents | Read and write（推分支） |
| Repository permissions → Pull requests | Read and write（建 PR、打标签、开 auto-merge） |
| Repository permissions → Metadata | Read-only（自动勾选） |
| Organization permissions | 不需要（个人仓库） |

**Classic PAT**（Tokens (classic)）勾选：

- `repo`（私有可见性与写内容；**账号必须是该仓库 admin**，否则改设置仍 403）
- 可选 `workflow`（本次改动涉及 `.github/workflows/`，推这类文件时需要）
- 不需要 `admin:org`（只有组织级 ruleset 才需要）

> 提示：GitHub 对 classic PAT 的仓库设置接口只校验「账号是否 admin」，不单独给 scope；
> 所以 403 时先确认 `https://github.com/kuiwa/TriageDeck/settings` 你能打开并保存。

**自检**：

```bash
./scripts/apply-github-settings.sh --diagnose
# 期望：login=kuiwa token=fine-grained|classic ... admin=true
# admin=false → 权限没配够，按上表补；不要加 --skip-preflight 硬闯
```

## 4. 服务端设置（必须由 admin 执行）

以下三种方式任选其一。

### 4.1 脚本（推荐）

```bash
# 有 gh：
gh auth login -s repo,admin:org
# 没有 gh（PAT，权限见 §3.1）：
export GH_TOKEN=<token>

./scripts/apply-github-settings.sh --diagnose  # 先确认 admin=true
./scripts/apply-github-settings.sh --dry-run   # 再看请求体（不调 API）
./scripts/apply-github-settings.sh
```

脚本在动任何设置前会先做 admin 预检；不满足时直接退出并打印缺哪项权限，
不会出现「改了 repo 设置、ruleset 却 403」的半成品状态（确需跳过用 `--skip-preflight`）。

脚本做的事：

1. `PATCH /repos/:owner/:repo`：`allow_auto_merge=true`、squash-only、`delete_branch_on_merge=true`。
2. 启用 `protect-default` ruleset（`enforcement=active`），规则：
   - `deletion`、`non_fast_forward`
   - `pull_request`：必需 PR、approvals=0（solo 可自合）、dismiss stale、解决会话、仅允许 squash
   - `required_status_checks`：上下文 `test`、`strict`（分支必须最新）

### 4.2 手工 UI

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

### 4.3 验收

```bash
# 有 gh：
gh api repos/kuiwa/TriageDeck --jq '{allow_auto_merge, allow_squash_merge, delete_branch_on_merge}'
gh api repos/kuiwa/TriageDeck/rulesets --jq '.[] | {id, name, enforcement}'
gh api repos/kuiwa/TriageDeck/rulesets/<id> --jq '.rules[] | {type, parameters}'

# 没有 gh（curl + PAT）：
api() { curl -sS -H "Authorization: Bearer $GH_TOKEN" -H "Accept: application/vnd.github+json" "https://api.github.com/$1"; }
api repos/kuiwa/TriageDeck | grep -oE '"allow_auto_merge": *(true|false)'
api repos/kuiwa/TriageDeck/rulesets | grep -oE '"name":"[^"]*"|"enforcement":"[a-z]*"'
api repos/kuiwa/TriageDeck/rulesets/<id> | grep -oE '"type":"[a-z_]*"|"context":"[^"]*"'
```

期望：`allow_auto_merge=true`、`enforcement=active`、`required_status_checks.required_status_checks[].context == "test"`。

## 5. 日常流程

```bash
export GH_TOKEN=<PAT>              # 没有 gh 时；有 gh 可省略
git switch -c feature/weather-x
# ... 改动、本地验证、提交 ...
./scripts/open-pr.sh --auto        # 推送 + 建 PR + 打 automerge 标签 + 开 auto-merge
```

盯检查：网页打开 PR 的 Checks 页，或（有 gh 时）`gh pr checks --watch`。

不需要自动合并时：

```bash
./scripts/open-pr.sh --no-label
# 取消已开启的 auto-merge：网页 PR 页 → Revert auto-merge；或（有 gh）
gh pr merge <number> --disable-auto
```

合并方式固定 squash，PR 标题建议保持 `Txx(module): 摘要`，便于追溯。

## 6. 限制与排障

| 现象 | 原因 / 处理 |
|---|---|
| PR 打标签后立刻合并，CI 还没跑完 | ruleset 没把 `test` 设为必需检查。先修 ruleset，再重新开启 |
| `Auto merge is not allowed` | 仓库未开启 Allow auto-merge（§4.2 第 2 步 / 脚本 PATCH 未生效） |
| `No GitHub token found` | 未设置 `GH_TOKEN`，也没有 gh 登录态/`~/.config/triagedeck/github-token` |
| `HTTP 401 Bad credentials` | PAT 过期或拼错；重新生成并 `export GH_TOKEN=...` |
| `HTTP 403 Resource not accessible by personal access token` | 典型是 **fine-grained PAT 没给 Administration: Read and write**，或账号不是仓库 admin。按 §3.1 重发 token；先用 `--diagnose` 看 `admin=true/false` |
| `--diagnose` 显示 `admin=false` | token 有效但无管理权：fine-grained 补 Administration，classic 确认账号是 admin |
| classic PAT 推送 `.github/workflows/**` 被拒 | 补 `workflow` scope |
| 工作流没触发 | 只对**同仓库**分支生效；fork PR 不参与。检查 head repo 与标签 |
| 分支落后导致检查不满足 | ruleset 开了 strict；`gh pr update-branch <number>` 或本地 rebase 后重推 |
| 撤掉 `automerge` 标签还在自动合并 | 标签只是触发器；需 `gh pr merge <number> --disable-auto` |
| 前端检查缺失 | 旧版 CI 只在 main 构建前端；本仓库已改为所有 PR 构建 |
| 合并后生产直接更新 | 预期行为：CD 监听 main 的 CI 成功并自动部署。如需停机窗口，先不要合并或临时禁用 CD |

## 7. 回滚

- 关闭所有自动合并：`Settings → Rules → protect-default` 改为 Disabled；或 `gh api -X PUT repos/:owner/:repo/rulesets/<id>` 传 `enforcement=disabled`。
- 关闭单个 PR：`gh pr merge <number> --disable-auto`。
- 回滚 workflow：删除 `.github/workflows/automerge.yml` 即可，不影响 CI/CD。
- 恢复直接 push：禁用 ruleset；但这会重新允许绕过 PR，不建议长期使用。

## 8. 相关

- ADR：[`docs/adr/0030-branch-pr-automerge.md`](../adr/0030-branch-pr-automerge.md)
- CD 说明：[`docs/ops/cd-deployment.md`](./cd-deployment.md)
