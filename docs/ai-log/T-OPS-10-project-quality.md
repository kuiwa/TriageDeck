# 项目质量整理与配置加固（2026-12-09）

- 给模型读了什么：`.local/prompt.md`（任务 28）、`AGENTS.md`、`docs/adr/0031-security-config-defaults-hardening.md`、`docker-compose.yml`、`compose.server.yml`、`.env.example`、`app/src/main/resources/application.yaml`、`keycloak/realm-export.json` 与 `triagedeck-spa-client.patch.json`、`deploy/nginx/*.conf`、`.github/workflows/{ci,cd}.yml`、`frontend/src/shared/api/apiClient.ts` 与各 feature hooks、`README.md`、`docs/00-index.md`、`docs/02-design.md`、`docs/plan-implementation.md`、`security`/`alert` 模块源码与测试。
- 一次通过还是返工：一次通过（配置与文档改动为主）。验证前先跑 `./gradlew -q projects --offline` 确认 `settings.gradle` 才是生效文件；`keycloak` 两个 JSON 首次替换少了一个逗号，已用 `git checkout` 回退后重做并通过 `json.load` 校验。
- 人工改了哪里：暂无。需人工关注：`docker compose config -q` 与 nginx 重新加载无法在本机验证（Docker daemon 未运行）；若要清理线上已有 realm 的 IP 回调，需执行 `keycloak-init` 或 Admin REST 同步。
