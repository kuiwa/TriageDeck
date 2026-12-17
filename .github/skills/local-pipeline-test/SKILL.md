---
name: local-pipeline-test
description: 在每次推送 Gitee 或 GitHub 之前，本地执行 MasterPipeline 中的 test 阶段命令（Gradle 测试），提前发现与 CI 一致的测试失败。当准备 push 到 origin/main 或 github、需要本地验证 CI 会跑的测试时使用。
---

# 推送前本地运行 MasterPipeline test

目标：推送 Gitee（`origin`）或 GitHub 之前，先在本地跑一遍 `.workflow/MasterPipeline.yml` 的 `test` 阶段，确保 CI 会跑的测试本地通过。
当前 `.workflow/MasterPipeline.yml` 的 `test` 阶段已注释（Gitee Go 构建时长额度不足），本 skill 成为推送前唯一的本地测试门禁，保证与 CI 同一验证口径。

## 何时运行（必须）

- **每次 `git push` 到 Gitee `main` 之前**（`./scripts/git-push.sh` 之前）。
- **每次 `git push` 到 GitHub 分支/PR 之前**（`github-ci-cd-release` skill 的推送步骤之前）。
- 修改了后端 Java 代码、测试、构建脚本（`build.gradle.kts`、`settings.gradle.kts` 等）后。
- 合并 PR 或触发 CD 前若本地尚未跑过，补跑一次。

## 怎么运行

```bash
# 运行 MasterPipeline test 阶段命令（等价于 ./gradlew test --no-daemon）
python3 .github/skills/local-pipeline-test/scripts/run_master_pipeline_test.py

# 查看将要执行的命令但不执行
python3 .github/skills/local-pipeline-test/scripts/run_master_pipeline_test.py --dry-run

# 指定额外 Gradle 参数（可选）
python3 .github/skills/local-pipeline-test/scripts/run_master_pipeline_test.py -- --info
```

脚本行为：
1. 读取 `.workflow/MasterPipeline.yml` 中 `stages[name=test]` 的 step `commands`，提取 Gradle 测试命令；
2. 忽略 Gitee 节点专用准备步骤（替换腾讯云镜像、curl 预热 wrapper 等），保留核心 `./gradlew test --no-daemon`；
3. 若 MasterPipeline 的 `test` 阶段已被注释/移除（目前已注释以节省 Gitee Go 额度），自动回退为 `./gradlew test --no-daemon`；
4. 在仓库根执行，失败返回非 0（此时禁止推送，先修复并重跑直到通过）。

## 和 CI/CD 的关系

- 本地通过后，推送 Gitee：按 `gitee-pipeline-monitor` 监控 Gitee Go。
- 推送 GitHub：按 `github-ci-cd-release` 走 PR → 检查 → merge → 触发 CD → 监控。
- 本 skill 只负责推送前的本地测试门禁；不代替 Gitee Go / GitHub Actions 的正式 CI 结果。
