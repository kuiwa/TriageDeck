# ADR-0126：暂停 Gitee Go 自动触发

## 背景

Gitee Go 构建时长额度不足，`.workflow/MasterPipeline.yml` 的 `test` 阶段已注释（提交 `cc36fef`）。但流水线仍监听 `main` 且 `stages` 无可执行内容，每次 push Gitee `main` 都会触发一次必然失败的运行，提交上出现红叉。文件需要保留以便后续恢复，不删除。

## 决策

- `.workflow/MasterPipeline.yml` 保留，`triggers.push.branches.precise` 从 `main` 改为不可达占位分支 `gitee-go-auto-trigger-disabled`，避免 push 触发。
- `stages` 全部注释并显式写成 `stages: []`，文件头部注释说明暂停原因与恢复步骤。
- 推送后需在 Gitee Go 控制台确认 `master-pipeline` 已停用/移除；控制台是最终生效面。
- 本地测试门禁不变：推送前仍执行 `.github/skills/local-pipeline-test`（脚本检测不到 `test` 阶段会回退到 `./gradlew test --no-daemon`）。

## 契约/代码改动清单

- `.workflow/MasterPipeline.yml`：修改 `triggers`、`stages` 与注释。
- `docs/ops/git-hosting-failover.md`：补充暂停说明。
- 无代码、接口、DDL 改动。

## 测试计划

- YAML 可解析，`triggers.push.branches.precise` 不含 `main`。
- 推送 Gitee 后在 Gitee 提交/流水线页面确认不再触发 `master-pipeline`。
- `python3 .github/skills/local-pipeline-test/scripts/run_master_pipeline_test.py` 仍可回退执行 Gradle 测试。

## 替代方案

- 删除 `.workflow/MasterPipeline.yml`：恢复成本高，用户要求保留。
- 仅注释 `triggers`：Gitee Go 可能按默认规则或校验报错，不保证不触发。
- 只在控制台停用：仓库侧仍监听 `main`，控制台重新导入会复活。

## 后果

- Gitee 侧自动 CI/CD 与 TCR 推送暂停；发布改走 GitHub Actions（`sync-from-gitee` → CI → `cd.yml`）。
- 恢复时改回 `main`、取消 `stages` 注释并在控制台启用。
