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
