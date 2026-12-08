# T-GUEST-01 官网游客登录（独立只读账号）

## 输入

- `.local/prompt.md` ONGOING 19：首页增加游客登录按钮，点击后自动用 viewer 用户登录。
- 相关文件：`keycloak/realm-export.json`、`keycloak/triagedeck-spa-client.patch.json`、
  `docker-compose.yml`（keycloak-init / app env）、`security` 的 `/runtime-config.js`、
  `frontend/src/auth/*`、`frontend/src/landing/*`、`scripts/deploy-server.sh`、`.github/workflows/cd.yml`。

## 过程

一次通过。先确认 `triagedeck-spa` 关闭了密码模式、viewer 角色只读，再按「独立 guest 账号 +
独立公共客户端」实现，避免 US-A5 演示临时给 viewer 加 `alert:clear` 时把写权限暴露到公网。
验证：`security` 单元测试 4 例（启用/关闭/空密码/引号转义）通过；`:security:test` 全量通过；
`npm run build` 通过；dev server 下 `/runtime-config.js` 输出 guest 配置，首页按钮与 `?guest=1` 链接正常；
`docker compose config --quiet` 通过。

## 人工改动

无。部署时需要 SSH 目标机执行一次 `keycloak-init`（CD 已自动执行）以在**已有 realm** 创建
guest 客户端与账号；`.env` 可选设置 `KC_DEMO_GUEST_PASSWORD`（默认 `change-me-guest`，
是故意公开的只读演示凭据）。
