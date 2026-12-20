# ADR-0105 前端静态资源缓存与压缩（/assets/**）

- 状态：已实施
- 日期：2026-12-20
- 影响：`SpaWebConfig`、`application.yaml`、静态资源响应头

## 背景

学习中心静态资源 `/assets/theme-*.js`（295KB）与 `/assets/learn-*.css`（42KB）每次加载耗时约 800ms，`curl` 排查发现：
1. 响应头为 Spring Security 默认的 `Cache-Control: no-cache, no-store, max-age=0, must-revalidate` + `Pragma: no-cache` + `Expires: 0`，浏览器无法缓存任何带 hash 的资源，每次进页面都完整重下；
2. 响应无 `content-encoding`（nginx 与 Tomcat 均未开启压缩），`theme` 包 295KB 裸传。

Vite 产物文件名带内容 hash（如 `theme-CNQpogXR.js`），内容变化必然改名，适合长缓存。

## 决策

1. **带 hash 资源长缓存**：`SpaWebConfig.addResourceHandlers` 对 `/assets/**` 设置
   `CacheControl.maxAge(365 天).cachePublic().immutable()`；入口 HTML（`/`、`/learn/index.html`、`/landing/index.html`）
   通过 `spring.web.resources.cache.cachecontrol.no-cache=true` 保持协商缓存（`Last-Modified` → 304）。
   Spring Security 的 `CacheControlHeadersWriter` 检测到响应已有 `Cache-Control` 会跳过，无需改动 SecurityConfig；
   `runtime-config.js` 仍由 Controller 单独设置 `no-store`。
2. **压缩**：`server.compression.enabled=true`，覆盖 `text/html,text/css,text/plain,text/javascript,application/javascript,application/json,image/svg+xml`，
   `min-response-size=1KB`。nginx 默认透传 `Accept-Encoding`，Tomcat 直接返回 gzip（`theme` 295KB → 约 86KB，CSS 42KB → 约 8KB），
   不改服务器 nginx 配置即可随镜像生效。

## 契约/代码改动清单

- `app/src/main/java/com/triagedeck/app/config/SpaWebConfig.java`：新增 `/assets/**` 资源处理器（一年 immutable）
- `app/src/main/resources/application.yaml`：静态资源默认 no-cache + `server.compression`
- 测试：`SpaWebConfigTest`（assets 长缓存头、入口 HTML no-cache）、`StaticAssetsSecurityTest`（Security 不覆盖资源缓存头）

## 测试计划

- `./gradlew :app:test --tests '*SpaWebConfigTest*'`
- `./gradlew :security:test --tests '*StaticAssetsSecurityTest*'`
- 部署后验证：`curl -sI -H 'Accept-Encoding: gzip' https://learn.kevivian.com/assets/theme-*.js` 应含
  `content-encoding: gzip` 与 `cache-control: public, max-age=31536000, immutable`；`/learn/index.html` 应为 `cache-control: no-cache`。

## 后果

- 正面：同一 hash 资源二次访问直接命中浏览器磁盘缓存（0 请求）；首次访问传输体积约为原来的 1/3~1/5。
- 负面：若线上替换同名资源而不改文件名，浏览器会继续使用旧缓存（Vite 构建天然带 hash，风险可控）。

## 提交记录

- commit-id：a7f0322
- 提交信息：`perf(learn): 静态资源长缓存与 gzip 压缩`
