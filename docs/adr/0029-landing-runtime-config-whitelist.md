# ADR-0029 官网入口补齐 `/runtime-config.js` 白名单与 favicon

- 状态：接受，已实施
- 日期：2026-12-08
- 影响：`deploy/nginx/triagedeck-landing.conf`、`frontend/index.html`、`frontend/landing/index.html`、
  `frontend/public/favicon.svg`、`app/src/main/resources/static/`（提交的前端产物）、
  `docs/ops/reverse-proxy.md`
- 依赖：ADR-0024（域名入口）、ADR-0028（游客只读登录）

## 背景

线上 `https://kevivian.com` 首页不显示「游客登录」按钮，浏览器控制台报：

```text
GET https://kevivian.com/runtime-config.js   404 Not Found
GET https://kevivian.com/favicon.ico         404 Not Found
```

排查结论：

1. `https://app.kevivian.com/runtime-config.js` 返回 200，内容含 `guest` 凭据，
   说明后端与应用镜像正常。
2. 根域是**白名单反代**：`deploy/nginx/triagedeck-landing.conf` 只放行 `/`、`/assets/`、
   `/favicon.ico`，其余 `location / { return 404; }`。`/runtime-config.js` 因此落到 404。
3. 官网按钮的显示条件是 `guestLoginAvailable()` → `window.__TD_CONFIG__?.guest`。
   脚本 404 后全局变量为空，按钮被静默隐藏，看不出任何报错原因。
4. favicon 404 的原因不同：nginx 确实代理了 `/favicon.ico`，但 jar 里从来没有这个文件。

## 决策

### 1. 根域白名单补 `/runtime-config.js`

```nginx
location = /runtime-config.js {
    proxy_pass http://127.0.0.1:8080;
    include /etc/nginx/snippets/triagedeck-proxy.conf;
}
```

- 该路径本身就是公开资源（`SecurityConfig` / `PermissionWebConfig` 已 `permitAll`），
  且响应带 `Cache-Control: no-store`，不加额外缓存策略。
- 仍然只放行这一条精确路径，不改成通配反代，避免把 `/api`、`/realms` 暴露到根域。

### 2. favicon 用 SVG，`/favicon.ico` 301 到它

- 新增 `frontend/public/favicon.svg`（Vite 会复制到产物根目录，随 jar 发布）。
- 两个入口 HTML 加 `<link rel="icon" type="image/svg+xml" href="/favicon.svg" />`。
- nginx 根域放行 `/favicon.svg`，`/favicon.ico` 返回 301 → `/favicon.svg`，
  这样老浏览器/直接猜测 ICO 的请求也不再是 404。

### 3. 同步提交的前端产物

`app/src/main/resources/static/` 是提交物（ADR-0014），本次重新 `npm run build` 后按
README 第 12 节同步，保证非 Docker 的 `./gradlew :app:bootJar` 也能拿到带
`/runtime-config.js` 与 favicon 的首页。Docker 构建本来就会用 `frontend/dist` 覆盖该目录。

## 契约/代码改动清单

- `deploy/nginx/triagedeck-landing.conf`：新增 `/runtime-config.js`、`/favicon.svg` 两个精确
  location，`/favicon.ico` 改为 301。
- `frontend/index.html`、`frontend/landing/index.html`：新增 favicon `<link>`。
- `frontend/public/favicon.svg`（新增）。
- `security/.../SecurityConfig.java`、`security/.../PermissionWebConfig.java`：把 `/favicon.svg`
  加进公开路径（`/favicon.ico` 原本已放行，但 jar 里从来没有该文件）。
- `app/src/main/resources/static/`：重新构建产物（`index.html`、`landing/index.html`、
  `assets/*`、`favicon.svg`）。
- `docs/ops/reverse-proxy.md`：拓扑图、验证清单、常见问题、变更记录。
- `docs/ops/cd-deployment.md`：变更记录。
- 契约、Casbin、DDL 无改动。

## 测试计划

1. `cd frontend && npm run build` 通过，`dist/index.html` 与 `dist/landing/index.html`
   均包含 favicon 链接，`landing` 保留 `<script src="/runtime-config.js">`，产物根有 `favicon.svg`。
2. 服务器执行安装脚本后：
   - `curl -s https://kevivian.com/runtime-config.js` → 200，含 `{"keycloakUrl":`
   - `curl -sI https://kevivian.com/favicon.svg` → 200，`image/svg+xml`
   - `curl -sI https://kevivian.com/favicon.ico` → 301
   - `curl -sI https://kevivian.com/api/whoami` → 404（白名单未被放宽）
3. 浏览器：首页出现「游客登录」，点击进入控制台后 `whoami` 为 viewer，清除按钮不可用。
4. `sudo nginx -t` 通过后 reload。

## 替代方案

- **根域整体反代到 app**：一条 `location /` 就够，但会把 `/api`、`/realms`、`/admin` 一起
  暴露到官网域名，攻击面变大，也破坏「根域只做公开页面」的边界。
- **把 runtime-config 内联进 landing bundle**：等于退回构建期注入，换端口/域名要重新构建，
  与运行期下发（ADR-0004）的设计相反。
- **官网按钮无条件显示，是否可游客登录交给 app 判断**：能掩盖此类 404，但会在游客入口
  关闭时给出一个点了就跳正常登录页的假按钮，误导访客。

## 后果

- 正面：官网游客入口恢复；配置缺失类故障有据可查（验证清单里加了这一条）。
- 正面：favicon 不再 404，浏览器标签页有图标。
- 负面：nginx 配置仍需在服务器上手工执行安装脚本（CD 只下发 compose 文件），
  本次修复必须配合 `sudo ./scripts/install-reverse-proxy.sh` 才生效。
- 回滚：还原 nginx 模板并重装 site 即可，不影响应用镜像。

## 提交记录

- `f331cc1` T-OPS-08(ops): 官网放行 /runtime-config.js 与 favicon [ai-generated]
