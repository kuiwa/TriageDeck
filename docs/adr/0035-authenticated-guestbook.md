# ADR-0035 登录用户留言板（含 guest）+ 管理员查看

- 状态：已实施（仓库侧）
- 日期：2026-12-10
- 影响：`:site` 模块新增 `guestbook` 包；迁移 `V4__guestbook_message.sql`；Casbin 策略；`security`；控制台前端
- 依赖：ADR-0028（游客只读登录）、ADR-0034（`site` 模块）、ADR-0001（Casbin 授权）

## 评审结论（2026-12-10）

- 可见范围：**由 Casbin 策略决定，不硬编码角色名**；本期给 `admin` 授予 `guestbook:read`。
  以后要让 operator 也能看，只改 `policy.csv`，不改代码；前端按 `/api/whoami` 返回的
  `guestbook:read` 权限决定是否显示列表。
- 写入范围：admin / operator / viewer（含 guest）都可以写。

## 背景

任务 #32 要求：登录用户（**包括 guest**）可以留言，留言持久化到数据库，admin 账户可以查看。

当前约束：

- 身份只来自 JWT：`CurrentActor(username, subject, roles)`；guest 登录使用的是 realm 用户 `guest`，
  角色为 `viewer`，凭据经 `/runtime-config.js` 公开下发（ADR-0028）——**任何人都能以 guest 身份写留言**。
- 每个 Controller 方法必须标注 `@RequirePermission(obj, act)`，且 obj/act 必须同时存在于
  `PermissionService.ACTIONS` 与 `policy.csv`，否则按「默认拒绝」处理。
- `audit_event.action` 有数据库 CHECK 约束，新增审计动作必须同步改契约、DDL 与枚举；
  本期不为此功能改审计契约。

## 决策

### 1. 独立表 `guestbook_message`（只增不改）

```sql
create table guestbook_message (
    id             uuid not null,
    author         varchar(128) not null,
    author_subject varchar(128) not null,
    content        varchar(1000) not null,
    created_at     timestamptz not null default now(),
    constraint pk_guestbook_message primary key (id),
    constraint ck_guestbook_message_content_len
        check (char_length(content) between 1 and 1000)
);

create index idx_guestbook_message_created
    on guestbook_message (created_at desc, id);
```

- `author` 存 JWT `preferred_username`，`author_subject` 存 `sub`；同名不同人可由 `sub` 区分。
- **不信任客户端传作者**：请求体只有 `content`，作者一律从已认证的 `CurrentActor` 取。
- 不存 IP、User-Agent、邮箱；留言不需要这些数据。
- 不建用户外键：本项目没有本地用户表，身份由 Keycloak 管理。

### 2. 权限：`guestbook` 对象

| obj | act | admin | operator | viewer（含 guest） | service |
|---|---|---|---|---|---|
| `guestbook` | `read` | ✅ | ❌ | ❌ | ❌ |
| `guestbook` | `write` | ✅ | ✅ | ✅ | ❌ |

- `PermissionService.ACTIONS` 增加 `"guestbook", List.of("read", "write")`。
- `policy.csv` 增加三行：`admin read+write`、`operator write`、`viewer write`。
- guest 的 realm 角色就是 `viewer`，所以「包括 guest」不需要额外账号或新角色。
- **这是对「guest 只读」的唯一例外**，且范围严格限定在 append-only 的留言表：
  guest 仍然不能读留言列表、不能清除告警、不能改天气配置。
- `SecurityConfig` 增加 `requestMatchers("/api/guestbook/**").authenticated()`（与其它 `/api` 一致，
  显式列出便于阅读；权限仍由拦截器判定）。

### 3. API

| 方法与路径 | 权限 | 语义 |
|---|---|---|
| `POST /api/guestbook/messages` | `guestbook:write` | 提交一条留言，返回创建结果 |
| `GET /api/guestbook/messages?page&size` | `guestbook:read` | 管理员分页查看，`created_at DESC, id DESC` |

请求 / 返回：

```json
// POST body
{ "content": "第一条留言" }

// 单条
{ "id": "uuid", "author": "guest", "content": "第一条留言",
  "createdAt": "2026-12-10T04:00:00Z" }

// GET 返回（沿用契约 0.2）
{ "items": [], "total": 0, "page": 0, "size": 20 }
```

- `content`：strip 后 1..1000 字符；空白/超长返回 `400 VALIDATION_FAILED`。
- 允许换行；前端用文本节点渲染并保留换行，不解析 Markdown、不注入 HTML。
- 分页参数按 `02b-contract.md §0.2`（`page` 0 基、`size` 默认 20、上限 100）。
- 集合为空时返回 `items: []`，不返回 null。

### 4. 防滥用：按 subject 的内存限流

guest 凭据是公开的，必须假设有人会脚本刷留言。本期采用最小成本限流：

- 同一 `author_subject`：**10 秒内最多 1 条**，**滚动 1 小时最多 30 条**。
- 超限返回 `429 RATE_LIMITED`（新增错误码，见契约 §4），`message` 按 `Accept-Language` 本地化。
- 实现：`ConcurrentHashMap<String, Deque<Instant>>` + 定期清理；单实例足够，重启后清零。
- 明确限制：多实例部署时不共享限流状态；届时改用 Redis（需另行评估与摄入队列的隔离）。
  本期不把留言限流塞进共享 Redis，避免重蹈 ADR-0015 的容量/淘汰问题。

### 5. 不新增审计动作（本期）

留言是 append-only、低风险、无状态变更的操作；把它纳入统一审计需要：

1. 在 `02b-contract.md §1.3` 新增 `GUESTBOOK_POSTED`；
2. 改 `audit_event` 的 CHECK 约束（新迁移）；
3. 扩展 `AuditAction` / `TargetType` 枚举与脱敏白名单。

这三步会把一个展示型功能升级成契约变更，收益（可追溯谁留了言）低于成本。**本期不做**；
留言本身带有 `author` 与 `created_at`，已满足「谁在什么时候说了什么」的最小追溯。
若后续需要审计或删除/审核能力，再单独提 ADR。

### 6. 控制台 UI

- 新增顶层 tab「留言板」，所有已登录角色可见（含 guest）。
- 表单：多行输入 + 字数计数（`x/1000`）+ 提交按钮；成功后提示「已提交，管理员可见」并清空输入。
- **列表只对 `guestbook:read` 显示**（当前只有 admin）：分页 20、按时间倒序、显示作者与时间；
  空状态给出提示。
- 不做编辑、删除、公开墙、我的留言；不做富文本。

## 契约 / 代码改动清单

| 文件 | 改动 |
|---|---|
| `docs/02b-contract.md` | §1.6 加 `content` 限制；§2 新增 `2.11 guestbook_message`；§3 新增 `#22 POST /api/guestbook/messages`、`#23 GET /api/guestbook/messages`；§4 新增 `RATE_LIMITED`；§5 新增 `guestbook` 字典与三行策略 |
| `docs/db/schema-v1.md` | ER/表职责/索引加入 `guestbook_message` |
| `docs/api/openapi.yaml` | 两个 path + `GuestbookMessageRequest/View/Page` schema；`ApiError.code` 枚举加 `RATE_LIMITED` |
| `app/src/main/resources/db/migration/V4__guestbook_message.sql` | 建表（唯一 SQL 副本） |
| `security/src/main/resources/casbin/policy.csv` | 三行策略 |
| `security/src/main/java/com/triagedeck/security/auth/PermissionService.java` | `ACTIONS` 增加 `guestbook` |
| `security/src/main/java/com/triagedeck/security/config/SecurityConfig.java` | `/api/guestbook/**` authenticated |
| `site/src/main/java/com/triagedeck/site/api/GuestbookController.java` | 两个端点 |
| `site/src/main/java/com/triagedeck/site/service/GuestbookService.java` | 校验、限流、写入、分页查询 |
| `site/src/main/java/com/triagedeck/site/repo/GuestbookRepository.java` | JDBC 实现 |
| `site/src/main/java/com/triagedeck/site/api/GuestbookExceptionHandler.java` | `RATE_LIMITED` → 429（带 `code/message/traceId`；不走 `/error` 的默认码） |
| `platform/src/main/resources/i18n/messages*.properties` | `error.http.429` / 限流文案（中英） |
| `site/src/test/java/com/triagedeck/site/...` | 服务 / 仓库 / 权限测试 |
| `frontend/src/features/guestbook/{components,hooks}` | 表单与管理员列表 |
| `frontend/src/App.tsx` | 新增 tab 与视图分支 |
| `frontend/src/shared/api/apiClient.ts` | `postGuestbookMessage()` / `getGuestbookMessages()` |
| `frontend/src/shared/i18n/messages/{zh,en}/guestbook.ts` | 文案（并接入 index） |
| `frontend/src/styles.css` | 表单/列表样式 |
| `docs/00-index.md` | ADR 索引范围更新 |

## 测试计划

1. `./gradlew :site:test`
   - 服务：空白/纯空格/超长内容 → `VALIDATION_FAILED`；正常内容写入；作者取自 actor 而不是请求体。
   - 限流：10 秒内第二条被拒；1 小时内第 31 条被拒；不同 subject 互不影响。
   - 仓库：Testcontainers PostgreSQL 插入多条，断言倒序与分页 `total`。
2. `./gradlew :security:test`
   - viewer/guest 可 `POST`，`GET` 为 403；
   - operator 可 `POST`，`GET` 为 403；
   - admin 可 `POST` 与 `GET`；
   - 匿名 `POST/GET` 为 401。
3. `./gradlew build` 全量。
4. `cd frontend && npm run typecheck && npm run build`。
5. 手工：游客登录 → 留言 → 提示成功；admin 登录 → 留言板列表能看到；普通 viewer 看不到列表；
   连发两条触发 429；超长内容被前端拦截/后端 400。

## 替代方案

- **Redis List 存留言**：写入快，但当前 Redis 无持久化、与摄入队列共用；留言是业务数据，拒绝。
- **复用 `audit_event` 存留言**：动作枚举与 CHECK 约束不匹配，语义也不对（审计不是业务内容），拒绝。
- **公开留言墙**：需求只要求 admin 查看；公开会引入内容审核与 XSS 面，本期不做。
- **不做限流**：guest 凭据公开，等于开放匿名写库，拒绝。
- **给 guest 单独开写权限角色**：需要改 Keycloak realm 与 Casbin 角色模型；viewer 写留言已经足够，
  且能覆盖真实 viewer 用户，拒绝为小功能扩角色体系。

## 后果

- 正面：满足「登录用户（含 guest）留言 + admin 查看」；表结构最小；权限边界清晰；无新依赖。
- 负面：guest「只读」原则出现一个明确例外；内存限流在多实例下失效；本期没有删除/审核/审计；
  admin 只能通过控制台列表查看，导出留待后续。
- 未处理：留言删除/屏蔽、举报、分页搜索、审计落库、跨实例限流。

## 提交记录

- commit-id：`36ec2cd3e38e267ef401c89366c253721ea0b497`
- 提交信息：`T31-33(site,landing): 官网访问计数、留言板与联系二维码 [ai-generated]`
