# 任务记录：官网首页（kevivian.com）与 i18n 基座

- 日期：2026-12-07
- 范围：根域 `kevivian.com` 上线 TriageDeck 官网首页（功能 / 技术栈 / Login），`www` 301；
  同时落地 i18n 基座（本次只覆盖落地页，为后续全套双语预留扩展点）。
- 变更文件：
  - 前端：`frontend/landing/index.html`、`frontend/src/landing/**`、`frontend/src/shared/i18n/**`、
    `frontend/src/shared/theme.css`、`frontend/vite.config.ts`、`frontend/src/main.tsx`、
    `frontend/src/styles.css`（移出 `:root` 令牌）、`frontend/.env.example`
  - 安全：`SecurityConfig`、`PermissionWebConfig` 放行 `/landing/**`；
    新增 `StaticAssetsSecurityTest`
  - 运维：`deploy/nginx/triagedeck-landing.conf`、`scripts/install-reverse-proxy.sh`、
    `.dockerignore`、`docs/ops/reverse-proxy.md`、`docs/ops/cd-deployment.md`、`README.md`

## 1. 本任务给模型读了什么

- `AGENTS.md`（硬约束、模块边界、提交与记录要求）
- `docs/ops/reverse-proxy.md`、`docs/ops/cd-deployment.md`、`docs/ops/cloudflare-tunnel.md`
- `deploy/nginx/*.conf`、`scripts/install-reverse-proxy.sh`、`docker-compose.yml`、`compose.server.yml`、`Dockerfile`
- `frontend/vite.config.ts`、`frontend/src/main.tsx`、`frontend/src/App.tsx`、`frontend/src/features/auth/hooks/useAuth.ts`
- `security/src/main/java/com/triagedeck/security/config/*`、`security/src/test/**/MetricsSecurityTest.java`
- `.github/workflows/ci.yml`、`.github/workflows/cd.yml`

## 2. 一次通过还是返工

- 方案阶段：追问两轮（范围 / 默认语言 / www 处理 / 语言传递方式），确认「仅落地页双语 + 跟随浏览器」。
- 实现阶段：一次通过，构建与测试全绿；小修一处——语言切换按钮的 `aria-label`
  原本都用「当前语言」，改为「切换到 X」。
- 验证：`npm run typecheck`、`npm run build`（产出 `dist/landing/index.html`）、
  `./gradlew :security:test --tests '*StaticAssetsSecurityTest*'`、nginx 配置用容器 `nginx -t` 校验、
  浏览器实测中英切换与 `?lang=en` 持久化。

## 3. 人工改了什么

- 无（待评审）。

## 4. 后续（不在本任务内）

- 全套双语：按 `docs/ops/reverse-proxy.md` 之外的设计说明，在 `shared/i18n/messages/{zh,en}/`
  下按 namespace 增文件，再逐模块替换文案。
- 后端错误 `message`、Keycloak 登录页语言、AI 回复语言需单独立项。

## 5. 追加：apex 备案拦截排查（2026-12-07 晚）

- 现象：`https://kevivian.com` 打不开（HTTP 302 到 `dnspod.qcloud.com/static/webblock.html`，HTTPS reset）；
  `app.kevivian.com` 正常。用户询问是否正常。
- 排查命令与结论：
  - `curl -sI http://kevivian.com/` → 302 webblock；`https://` → reset；
  - `curl -sI -H 'Host: app.kevivian.com' http://1.15.146.245:8080/` → 同样 302
    → 拦截按 Host/SNI 生效，**换端口不能绕过**；只有 Host=IP 才 200；
  - 结论：腾讯云未备案域名拦截。备案登记的是 `app.kevivian.com`，apex 未登记，属正常现象，与本次改动无关。
- 顺带修正体验问题：`http://1.15.146.245:8080/landing` 报 `NOT_FOUND`。
  Spring Boot 只对根路径做 `index.html` 欢迎页，子目录不会自动解析。
  在 `SpaWebConfig` 增加 `/landing` → `redirect:/landing/index.html`、`/landing/` → forward。
- 文档：`docs/ops/reverse-proxy.md` 新增 §6.1「未备案拦截」，`docs/ops/cd-deployment.md` §0.1 标注官网备案前不可用。
- 未做：境外托管 / 境外反代（用户选择等备案）；未改 DNS、nginx、Keycloak。
