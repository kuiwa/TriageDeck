# ADR-0030 分支推送 + PR + Automerge

- 状态：已采纳
- 日期：2026-12-09
- 相关：ADR-0014（前端构建进 CI）、`docs/ops/cd-deployment.md`

## 背景

目前 `main` 允许直接 push，历史提交里直接 push 与 squash PR 混用；ruleset `protect-default` 虽已创建
但处于 `disabled`，只包含删除与 non-fast-forward 保护。CI 只有一个 job `test`，且前端 `npm ci` /
`npm run build` 仅在 push `main` 时执行，PR 检查并不覆盖前端。CD 监听 `main` 的 CI 成功后自动发布并部署，
没有 environment 审批。

需要一条可复用的流程：agent 或开发者把改动推到 feature 分支、开 PR、由 CI 把关，低风险改动通过
`automerge` 标签自动 squash 合并。

## 决策

1. 采用「feature 分支 → PR → 必需检查 → squash 合并」流程，禁止直接 push `main`。
2. 自动合并由 PR 标签 `automerge` 显式触发，且只对**同仓库、非 draft** 的 PR 生效；fork PR 不参与。
3. `automerge.yml` 只调用 `gh pr merge --auto --squash --delete-branch`，不 checkout、不执行 PR 代码，
   不使用 `pull_request_target`。
4. ruleset `protect-default` 启用，并加入 `pull_request` + `required_status_checks(context=test, strict)`。
   **必须先配置必需检查，再开启 Allow auto-merge**，否则 auto-merge 会立即合并。
5. CI 的前端构建扩展到所有 PR，使必需检查覆盖前端。
6. 保持 CD 现状（合并 `main` 即部署），文档中显式标注 `automerge` 标签等同于允许直接发布。

## 契约/代码改动清单

| 文件 | 改动 |
|---|---|
| `.github/workflows/ci.yml` | 前端构建对 PR 也执行；新增 workflow 级 concurrency |
| `.github/workflows/automerge.yml` | 新增 label 门控的 auto-merge 工作流 |
| `.github/pull_request_template.md` | 新增 PR 模板（任务号、验收、回滚点、CD 风险） |
| `scripts/open-pr.sh` | 新增：推送分支、建 PR、可选开 auto-merge、`--dry-run` |
| `scripts/apply-github-settings.sh` | 新增：幂等应用 repo 设置与 ruleset，`--dry-run` |
| `docs/ops/branch-pr-automerge.md` | 新增：设置顺序、验收命令、排障、回滚 |
| `AGENTS.md` §8 | 更新为分支 + PR + squash 合并流程 |

不改 DDL、不改 REST 契约、不改业务代码、不新增依赖。

## 测试计划

1. YAML 解析：`ci.yml`、`automerge.yml`、`cd.yml` 语法通过。
2. `bash -n scripts/open-pr.sh scripts/apply-github-settings.sh`；两个脚本 `--dry-run` 输出符合预期。
3. `cd frontend && npm run typecheck`（或 `npm run build`）确认新增的 PR 前端步骤可执行。
4. 服务端设置后：`gh api repos/kuiwa/TriageDeck --jq .allow_auto_merge` 为 `true`；
   ruleset `enforcement=active` 且包含 `required_status_checks` 的 `test`。
5. 端到端：建测试分支 → `./scripts/open-pr.sh --auto` → PR 自动打标签并开启 auto-merge →
   `test` 通过后自动 squash 合并 → CD 行为符合预期。

## 替代方案

- **只用本地 `gh pr merge --auto`，不加 workflow**：可行，但换机器/换 agent 后行为不一致，
  且无法在 GitHub UI 上复现触发条件。
- **所有 PR 自动合并**：风险过高，无法区分文档改动与业务改动，且合并即生产部署。
- **`pull_request_target` + 执行 PR 代码**：会暴露写权限 token 给 fork 代码，禁用。
- **改用 merge queue**：能减少串行合并的 stale 重跑，但当前单人维护、并发低，暂不引入。
- **部署改成 environment 审批**：更安全，但按本次需求保持自动部署，仅记录风险。

## 后果

- 正面：main 只能经 PR 合入；PR 必须通过后端测试与前端构建；低风险改动可无人值守合并；
  历史保持 squash 单提交。
- 负面：合并 `main` 仍会自动部署生产，误合并的代价高；fork PR 需维护者批准；
  首次配置需要 admin 权限（脚本或 UI）。
- 回滚：禁用 ruleset 或删除 `automerge.yml`；单个 PR 用 `gh pr merge <n> --disable-auto` 取消。

## 修订记录

### 2026-12-09：无 `gh` 环境支持（T-OPS-09）

- 新增 `scripts/lib/github-api.sh`：统一 token 解析（`$GH_TOKEN` → `$GITHUB_TOKEN` → `gh auth token` →
  `~/.config/triagedeck/github-token`，后者须 600）与 REST/GraphQL 调用；有 `gh` 用 `gh`，没有则用 curl。
- `scripts/open-pr.sh`、`scripts/apply-github-settings.sh` 改为走该 lib：建 PR、打标签、
  `enablePullRequestAutoMerge`（GraphQL，`SQUASH`）、repo 设置与 ruleset 全部可用 curl + PAT 完成。
- 文档补充三条无 `gh` 路径（便携二进制 / PAT + curl / 纯网页）与 401/403 排障。
- 契约与工作流未变；token 只进 `Authorization` 头，不打印、不落盘。

### 2026-12-09：权限诊断（T-OPS-10）

- 现场报错 `403 Resource not accessible by personal access token`：fine-grained PAT 未给
  **Administration: Read and write**，仅 `repo` 内容权限不足以改仓库设置与 ruleset。
- `github-api.sh` 增加 `gh_api_token_info`（只报 login/类型/scope，不回显 token）与
  `gh_api_check_admin`；`apply-github-settings.sh` 增加 `--diagnose` 和写前 admin 预检，
  403 时打印所需权限，避免只改一半。
- 文档 §3.1 给出 fine-grained / classic 两种权限勾选表。

## 提交记录

- `c64c9b7` T-OPS-08(ci): 分支推送 + PR + label 门控 automerge [ai-generated]
- T-OPS-09(ci): 无 gh 环境改用 curl + PAT（见修订记录，`6d4ee14`）
- T-OPS-10(ci): PAT 权限诊断与 admin 预检（`5994846`）
