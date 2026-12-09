# 官网游客登录按钮消失：根域运行期配置白名单回归修复（2026-12-09）

- 给模型读了什么：用户反馈（线上 `https://kevivian.com` 游客登录按钮消失）、`frontend/landing/index.html`、`frontend/src/landing/appLink.ts`、`LandingApp.tsx`、`security/.../RuntimeConfigController.java`、`deploy/nginx/triagedeck-landing.conf`、`deploy/nginx/triagedeck-proxy.conf`、`scripts/install-reverse-proxy.sh`、`docs/ops/reverse-proxy.md`、`app/src/main/resources/application.yaml`（guest 段）、`docker-compose.yml`（x-guest-password 锚点）、未合并分支 `bugfix_2353_runtime_config_error`（commit `f331cc1`）。同时用 `curl` 对比了 `app.kevivian.com/runtime-config.js` 与 `kevivian.com/runtime-config.js` 的实际响应。
- 一次通过还是返工：一次通过定位。根因是根域 nginx 白名单缺 `/runtime-config.js`（返回 nginx 自带 404），后端 `app.kevivian.com` 的配置含 `guest` 字段、属正常；同处修复曾存在于未合并分支且 ADR 编号与主线 0029 撞车，因此回归被掩盖。
- 人工改了哪里：暂无。需人工执行：在服务器上 `sudo ./scripts/install-reverse-proxy.sh --landing-domain kevivian.com` 重装 site（仓库模板不会自动下发），再用 `curl -s https://kevivian.com/runtime-config.js` 复核。
