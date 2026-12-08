# ADR-0029 控制台「返回首页」入口：运行期下发官网地址

- 状态：接受，已实施
- 日期：2026-12-09
- 影响：`security` 的 `/runtime-config.js`、`frontend` 控制台顶栏、`docker-compose.yml` / `compose.server.yml`、`app` 配置
- 依赖：ADR-0024（域名入口）、ADR-0027（部署原子替换）

## 背景

生产入口有两个不同源的名字：

- 官网：`https://kevivian.com`（根域，只暴露 `/`、`/assets/`、`/favicon.ico` 白名单）
- 控制台：`https://app.kevivian.com`（同一镜像，统一反代 `/`、`/realms/`、`/admin/`）

控制台没有任何回官网的入口，用户只能手改地址栏。但首页地址不能写死进前端产物：

1. 本地 Vite dev、`docker compose` 全栈、IP 直连（jar 内含 landing 页）都只有**一个源**，
   官网就是同源的 `/landing/index.html`；写死根域会把本地用户带去线上。
2. 根域是部署事实（换域名、临时预览、备案前用 IP），不能在构建期固化，
   否则换入口要重新 build 前端 —— 与 ADR-0024/0028 的运行期配置原则冲突。

## 决策

### 1. `/runtime-config.js` 增加可选 `homeUrl`

`RuntimeConfigController` 读取 `app.home-url`（`APP_HOME_URL`），非空时输出
`homeUrl` 字段；为空时**不输出**该字段。响应仍是 `no-store`、公开、未鉴权
（登录前就该可读，且不含任何秘密）。

### 2. 默认值分层

| 环境 | `APP_HOME_URL` | 结果 |
|---|---|---|
| 本地 `docker-compose.yml` | 空 | 前端回退同源 `/landing/index.html` |
| `./gradlew :app:bootRun` | 空 | 同上（Vite dev 的 landing 入口） |
| 服务器 `compose.server.yml` | `https://kevivian.com`（可用 `.env` 覆盖） | 跨源跳根域 |

`application.yaml` 的默认值保持空字符串，保证镜像缺少外部配置时也能独立工作。

### 3. 前端单一解析函数

新增 `frontend/src/shared/homeLink.ts`：`buildHomeUrl()` = `window.__TD_CONFIG__.homeUrl`
非空则用之，否则 `/landing/index.html`。控制台顶栏（`Topbar`）在账号区最前面渲染
「返回首页」次要按钮（i18n `common.action.home`，中英文各一条），同标签页跳转。

不做域名猜测（例如把 `app.` 前缀替换成根域）：入口换域名时猜测必然出错，
而且 dev/IP 场景根本没有可推导的对应关系。

## 契约/代码改动清单

- `security/.../api/RuntimeConfigController.java`：新增 `homeUrl` 构造参数与输出分支（尾斜杠归一化）。
- `security/src/test/.../RuntimeConfigControllerTest.java`：配置后下发、空白时省略。
- `app/src/main/resources/application.yaml`：`app.home-url: ${APP_HOME_URL:}`。
- `docker-compose.yml`：app 环境 `APP_HOME_URL: ${APP_HOME_URL:-}`（本地留空）。
- `compose.server.yml`：app 环境 `APP_HOME_URL: ${APP_HOME_URL:-https://kevivian.com}`。
- `frontend/src/auth/runtimeConfig.ts`：`RuntimeConfig` 增加 `homeUrl?`。
- `frontend/src/shared/homeLink.ts`（新增）、`features/alerts/components/Topbar.tsx`、
  `shared/i18n/messages/{zh,en}/common.ts`。
- `.env.example`：`APP_HOME_URL` 说明（注释形式，默认不设）。
- 不改 DDL、不改 REST 契约（`/runtime-config.js` 不是 OpenAPI 内的业务接口）、不新增依赖。

## 测试计划

1. `./gradlew :security:test --tests '*RuntimeConfigControllerTest*'`：
   配置 `https://kevivian.com/` 时输出 `"homeUrl":"https://kevivian.com"`；空白时无该字段。
2. `cd frontend && npm run build`：类型与打包通过。
3. 本地全栈：打开 `http://localhost:8080`，顶栏「返回首页」→ `/landing/index.html`。
4. 服务器：`curl -s https://app.kevivian.com/runtime-config.js` 应含
   `"homeUrl":"https://kevivian.com"`；点击按钮回到官网根域。

## 替代方案

- **前端写死 `https://kevivian.com`**：本地栈与 IP 直连会跳到线上，且换域名要重build。
- **按 `location.hostname` 猜**：`app.x` → `x` 的规则对 dev/IP/自定义域名都不成立。
- **新开一个后端重定向端点 `/home`**：多一次跳转、多一个端点，还要处理语言参数，
  收益不抵成本。
- **不做运行期配置，只做同源 `/landing/index.html`**：线上会在 `app.kevivian.com`
  上出现第二份官网，与根域的 SEO/白名单策略冲突。

## 后果

- 正面：控制台一键回官网；同一镜像适配本地与线上；入口地址改配置即可，不必重build。
- 负面：多一个部署变量（有默认值，运维可忽略）；服务器若手工改了 `APP_HOME_URL` 而未
  同步 `.env` 备份，回滚后可能回到默认根域（仍可用）。
- 回滚：删按钮或让 `APP_HOME_URL` 指向同源 landing 即可，无数据与契约影响。

## 提交记录

- `872ecc8` T-HOME-01(console): 控制台增加返回首页入口 [ai-generated]
