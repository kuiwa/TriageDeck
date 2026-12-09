# T-OPS-08 分支推送 + PR + Automerge

- 本次给模型读了：`AGENTS.md`、`.local/prompt.md`、`.github/workflows/ci.yml`、`.github/workflows/cd.yml`、
  `scripts/git-push.sh`、`docs/plan-implementation.md`、`docs/ops/cd-deployment.md`、GitHub API
  （仓库元数据与 ruleset 29028739）。
- 一次通过还是返工：一次性实现；仅调整了 settings 脚本的收尾查询与日志编号（T-OPS-07 已被 CD 可写性任务占用）。
- 人工改了哪里：服务端 GitHub 设置（Allow auto-merge、ruleset 启用与必需检查 `test`）需仓库管理员执行
  `./scripts/apply-github-settings.sh` 或按 `docs/ops/branch-pr-automerge.md` §3.2 手工配置；本机无 `gh`/admin 凭据，
  未代为执行。

## 验证记录

- `bash -n`：`scripts/open-pr.sh`、`scripts/apply-github-settings.sh` 通过。
- `--dry-run`：两个脚本只打印、不发请求。
- YAML：三个 workflow 解析通过（见提交前验证输出）。
- 前端：`npm run typecheck` 在 PR 分支上可执行。

## 追加（T-OPS-09，2026-12-09 11:2x）

- 用户反馈本地装不了 `gh`。新增 `scripts/lib/github-api.sh`（token 解析 + REST/GraphQL + curl 回退），
  `open-pr.sh` / `apply-github-settings.sh` 去掉硬依赖 `gh`。
- 验证：`bash -n` 三个脚本通过；无 token 时输出指引；伪造 token 时 REST 401 被正确识别并退出 1；
  JSON 转义用 jq 往返校验通过；OpenGraphQL payload 用 `jq -e` 解析通过；`open-pr.sh --dry-run` 走通全部参数组合。
- 人工：仍需仓库 admin 提供 PAT（`repo` scope）或执行网页步骤；token 不入库。

## 追加（T-OPS-10，2026-12-09 11:5x）

- 用户报 `403 Resource not accessible by personal access token`：原因是 fine-grained PAT 缺
  `Administration: Read and write`，不是脚本 bug。
- 新增 `--diagnose`（login/类型/scope + `permissions.admin`）与写前 admin 预检；403 自动打印所需权限。
- 修 `X-OAuth-Scopes` 解析（`OAuth` 大写 A 未匹配，误判 classic 为 fine-grained）。
- 验证：mock 服务分别以 admin=false/admin=true 跑通「诊断失败退出 1」「诊断成功 + apply 成功」
  「`--skip-preflight` 时 403 打印权限提示」三条路径。
- 人工：用户需按其 token 类型重发权限，然后 `--diagnose` 确认 `admin=true`。
