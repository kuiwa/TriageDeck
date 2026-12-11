# ADR-0038 学习中心：任务列表 500 修复与账号入口

- 状态：已实施（仓库侧；待 CI 与生产验证回填）
- 日期：2026-12-11
- 影响：`:learn` 仓库层 4 条查询；学习中心前端（`frontend/src/learn/**`）；`learn` 测试依赖
- 依赖：ADR-0037（学习中心与教材 RAG）、ADR-0001（Casbin 授权）

## 背景

任务 #34（学习中心）已上线（PR #60/#61，镜像 `d336e47`），随后出现两个问题：

1. **#35 bugfix**：`GET /api/learn/tasks?page=0&size=50` 返回 500。
   生产日志（`triagedeck-app-1`）：
   ```
   BadSqlGrammarException: bad SQL grammar
     [select count(*) from learn_upload_task t where t.owner_subject = ? and (? is null or t.child_id = ?)]
   caused by PSQLException: ERROR: could not determine data type of parameter $2
   ```
2. **#36 bugfix/enhance**：学习中心没有「注册」入口，也看不到当前登录的是谁。

根因（#35）：JDBC 走服务端预编译，参数本身**没有类型**。`? is null` 这种写法
Postgres 无法推断 `$2` 的类型，于是直接拒绝执行——与数据无关，任何 `childId` 为空的请求都会 500。
同一个坏写法还出现在 `LearnSummaryRepository` 的阶段汇总查询里（同样会 500，只是还没被点到）。

## 决策

### 1. 查询参数显式 `cast(:childId as uuid)`

```sql
and (cast(:childId as uuid) is null or t.child_id = cast(:childId as uuid))
```

- 只改 SQL 文本，不改表结构、不改接口、不改服务层签名。
- 覆盖 4 条查询：`LearnTaskRepository#findPage`、`#countPage`、
  `LearnSummaryRepository#findStageReports`、`#countStageReports`。
- 已在生产库用 `PREPARE`（只读，不改数据）复现：旧写法报 `could not determine data type of parameter $2`，
  新写法 4 条全部 `PREPARE` 成功并返回 0 行。

### 2. 回归测试用真 Postgres，不靠 mock

新增 `learn/src/test/java/com/triagedeck/learn/repo/LearnSqlIT.java`：

- Testcontainers 起 `postgres:16`，用仓库里的 Flyway 迁移（`learn` 测试源集已挂载
  `app/src/main/resources/db/migration`）建表，再实例化真实仓库类跑查询；
- 覆盖「不传 childId（线上出错的那条）」与「传 childId」两条路径，任务与阶段汇总各一组；
- 不引入 `testcontainers:junit-jupiter`（清单外依赖）：容器在 `@BeforeAll` 手工启动，
  Docker 不可用时用 `Assumptions` 跳过，CI（ubuntu runner 有 Docker）真实执行。

> 已知局限：本地 Docker 29 的最小 API 版本（1.44）高于 Testcontainers 1.20.3 客户端的 1.32，
> 本机跑会走「跳过」分支。SQL 语义已在生产库 `PREPARE` 与一个临时本地容器（同一条 SQL）上验证。

### 3. 学习中心增加登录门与账号区（#36）

- **未登录**不再静默跳转 Keycloak，改为渲染登录门：标题 + 「登录」「注册新账号」+「返回首页」。
- **注册**走 OIDC `prompt=create`：Keycloak 26 实测会直接渲染注册表单（`register.ftl`），
  不需要先到登录页找 `Register` 链接，也不用新增后端接口。
- **顶栏显示当前用户**：优先学习中心档案昵称（`learn_profile.display_name`），
  否则回落 Keycloak `preferred_username`/`name`/`email`；右侧提供「退出登录」
  （`signoutRedirect`，`post.logout.redirect.uris` 已覆盖 learn 域）。
- 为什么保留登录门而不是继续自动跳转：`userStore` 是 `InMemoryWebStorage`（AGENTS §2.1.6
  禁止把 token 放 localStorage/sessionStorage），刷新后必然无本地用户；自动跳转会让首次访问者
  直接落到 Keycloak 登录页，「注册」入口就藏起来了——正是 #36 抱怨的点。

### 4. 任务 #37 / #38 的结论（本次不实施）

- **#37 用户与权限**：保持**单 realm `triagedeck`**。权限隔离已由 Casbin 保证
  （`learner` 只有 `learn read/write`；`viewer/guest` 无 learn；控制台对象 `learner` 一个都没有）。
  拆独立 realm 隔离的是**用户池**，需要双 issuer 解析、两套 client/脚本/账号，
  且 SSO 会话不跨 realm。仅当学习中心要面向公众大规模注册且不允许账号出现在控制台 realm 时才值得做。
  副作用记录：`registrationAllowed` 是 realm 级，所以控制台登录页也会出现 `Register` 链接，
  注册用户只拿到 `learner`，对控制台零权限。
- **#38 域名**：保持现状（方案 A）。`app.kevivian.com` 是 OIDC `iss`、`KC_HOSTNAME`、
  全部 redirect URI、证书 lineage、nginx site 与 CI/CD 变量的锚点；改 issuer 会让所有已登录会话失效，
  漏改一处即生产登录不可用。`app.kevivian.com` 本就是 `kevivian.com` 的下级域名，
  门户继续承担入口职责。需要品牌名时再加 `triagedeck.kevivian.com` → 301，不动 issuer。

## 契约 / 代码改动清单

| 文件 | 改动 |
|---|---|
| `learn/.../repo/LearnTaskRepository.java` | `findPage`/`countPage` 改为 `cast(:childId as uuid)` |
| `learn/.../repo/LearnSummaryRepository.java` | `findStageReports`/`countStageReports` 同上 |
| `learn/src/test/java/com/triagedeck/learn/repo/LearnSqlIT.java` | 新增真库回归测试（4 个用例） |
| `learn/build.gradle.kts` | 测试依赖增加 testcontainers-postgresql、flyway-core/postgresql、postgresql 驱动（均在 AGENTS §4 清单内） |
| `frontend/src/learn/userManager.ts` | `signinWithLocaleLearn("login"\|"register")`（`prompt=create`）、`signoutLearn()` |
| `frontend/src/learn/LearnApp.tsx` | 登录门、顶栏当前用户、退出登录 |
| `frontend/src/learn/learn.css` | 登录门、账号区与次级按钮样式 |

**无** DDL、API 契约、OpenAPI、Casbin 策略、nginx、compose 改动。

## 测试计划

1. `./gradlew :learn:test :security:test`（本机 Docker 不可用时 `LearnSqlIT` 跳过，其余必过）。
2. `./gradlew :learn:test --tests '*LearnSqlIT*'`（有 Docker 的机器/CI）：4 个用例全绿。
3. `cd frontend && npm run typecheck && npm run build`。
4. 生产只读验证（不改数据）：
   `PREPARE` 旧写法应报 `could not determine data type of parameter $2`，新写法应成功。
5. 上线后：admin 打开 `/api/learn/tasks?page=0&size=50`，日志不再出现 `could not determine data type`。

## 替代方案

- **服务层按 childId 是否为空拼两条 SQL**：同样可行，但 4 条查询要各写两份字符串；
  `cast` 只改一处，且保留原有动态条件，选后者。
- **给参数显式 `setNull(VARCHAR)` / 用 `Types.OTHER`**：需要逐处改 `MapSqlParameterSource`，
  容易漏；SQL 内 cast 更直观。
- **用 `::uuid` 强转**：与 `cast(... as uuid)` 等价，但 Spring 的具名参数解析器对 `::` 更敏感，保守选 `cast`。
- **拆独立 realm 解决 #37**：见 §4，成本远高于收益，本期不做。
- **改 issuer 换域名解决 #38**：高风险低收益，拒绝。
- **学习中心把 token 存 sessionStorage 以免每次刷新重登**：违反 AGENTS §2.1.6，拒绝。

## 后果

- 正面：500 根治（任务列表与阶段汇总两条链路同时修好）；首次访问者有明确的「登录/注册」入口；
  当前登录身份可见、可退出；新增的真库回归测试能挡住同类 SQL 写法再次引入。
- 负面：`LearnSqlIT` 依赖 Docker，本机新版 Docker 与 Testcontainers 1.20.3 不兼容时会静默跳过
  （已在测试里写明原因）；登录门会让每次刷新多一次点击（InMemory 存储的必然结果）。
- 未处理：控制台登录页的 `Register` 链接（realm 级开关，需自定义 theme 才能按 client 隐藏）；
  域名与 realm 重构；教材 PDF/Word 解析；多实例任务队列。

## 提交记录

- commit-id：`494c9e9`
- 提交信息：`learn(fix): 修复任务列表与阶段汇总 SQL 500，学习中心增加登录/注册入口与当前用户 [ai-generated]`
