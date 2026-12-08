# T-HOME-01 控制台「返回首页」入口

## 输入

- `.local/prompt.md` ONGOING 21：`https://app.kevivian.com/` 增加一个返回 home 页的按钮。
- `.local/prompt.md` ONGOING 22：官网「登录控制台」与「登录」有什么区别（question）。
- 相关文件：`security` 的 `/runtime-config.js`、`app/src/main/resources/application.yaml`、
  `docker-compose.yml`、`compose.server.yml`、`frontend/src/shared/homeLink.ts`、
  `frontend/src/features/alerts/components/Topbar.tsx`、中英文 `common.ts`。

## 过程

一次通过。官网与控制台不同源，首页地址由 `APP_HOME_URL` 经 `/runtime-config.js` 下发；
本地栈与 IP 直连留空，前端回落到同源 `/landing/index.html`，避免把本地用户带去线上。

验证：`./gradlew :security:test --tests '*RuntimeConfigControllerTest*'` 6 例通过；
`cd frontend && npm run build` 通过；mock 模式 dev server 顶栏出现「返回首页」并正确跳到
`/landing/index.html`；`docker compose config` 在本地与服务器两套文件下分别渲染出
空值与 `https://kevivian.com`。

问题 22 的结论：两个按钮指向同一个 `buildAppLoginUrl(locale)`，只有位置、样式与文案不同；
「游客登录」才是另一条路径（`?guest=1` + 独立只读账号）。建议统一文案。

## 人工改动

无。服务器若要改官网域名，只需在 `/opt/triagedeck/.env` 加 `APP_HOME_URL=...`；
不设置时 `compose.server.yml` 默认 `https://kevivian.com`。
