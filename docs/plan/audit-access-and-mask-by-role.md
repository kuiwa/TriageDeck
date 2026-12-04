# 审计日志：按角色开放 + 字段脱敏 实施方案

> 适用项目：TriageDeck（Java 21 + Spring Boot + Keycloak + Casbin）
> 目标：`operator` 和 `viewer` 都能查询审计日志（demo 需要有人看见效果），但都只能拿到脱敏数据。
> 原则：**一套接口、两种视图、白名单输出**。不做行级动态权限，不做复杂 matcher。
>
> 此方案文档为早期草案，已由 [ADR-0013](../adr/0013-audit-mask-by-casbin-action.md) 与 `docs/02b-contract.md` 定稿；当前接口路径、Casbin obj 名和字段白名单以二者为准。

---

## 1. 结论先行

| 角色 | 能否查审计日志 | 拿到什么 | 实现方式 |
|---|---|---|---|
| admin | ✅ | 原始全量字段 | 返回 Raw DTO |
| operator | ✅ | 脱敏后的字段 | 返回 Masked DTO |
| viewer | ✅ | 脱敏后的字段（与 operator 完全一致） | 返回 Masked DTO |
| 未登录 / 其他角色 | ❌ 403 | —— | Casbin 拒绝 |

只有一条决策点：**Casbin 判定动作是 `read_raw` 还是 `read_masked`**，其余全部是 DTO 转换。

**运行期只有两个分支**：`read_raw` → Raw DTO；`read_masked` → Masked DTO。operator 和 viewer 落在同一个分支里，代码上不需要区分这两个角色。

**不做的事情（避免过度设计）**：
- 不做行级过滤（不按 actor、不按 userId 过滤数据行）
- 不做 SQL 视图、不做网关 JSON 改写
- 不做字段级动态策略表（不把「哪些字段可看」写进数据库）
- 不做审计日志的双重加密或分级密钥

---

## 2. 角色与审计动作定义

Casbin 里的资源与动作：

- 资源（obj）：`audit_log`
- 动作（act）：
  - `read_raw`：读原始日志
  - `read_masked`：读脱敏日志

Keycloak realm role 直接作为 Casbin 的 `sub`：

| Keycloak role | Casbin act | 视图 |
|---|---|---|
| `role:admin` | `read_raw` | 原始 |
| `role:operator` | `read_masked` | 脱敏 |
| `role:viewer` | `read_masked` | 脱敏 |

> operator 与 viewer 在审计日志这一块是**同权**：同样的动作、同样的 DTO、同样的字段规则。
> 两者只在业务模块（如工单处理）上有差别，审计查询不参与这种区分。
> 角色名以 Keycloak 实际配置为准；若实际叫 `ROLE_OPERATOR` / `ROLE_VIEWER`，映射时统一转小写即可。

---

## 3. Casbin 配置

### 3.1 model.conf

```ini
[request_definition]
r = sub, obj, act

[policy_definition]
p = sub, obj, act

[role_definition]
g = _, _

[policy_effect]
e = some(where (p.eft == allow))

[matchers]
m = g(r.sub, p.sub) && r.obj == p.obj && r.act == p.act
```

### 3.2 policy.csv

```csv
# 角色直接授权，不用继承层级
p, role:admin,    audit_log, read_raw
p, role:operator, audit_log, read_masked
p, role:viewer,   audit_log, read_masked
```

> 注意：`read_raw` 与 `read_masked` 是**并列**动作，不是包含关系。
> operator / viewer **都没有** `read_raw`，所以永远走不到原始 DTO。
> 后续再加其他普通业务角色，只需在 policy.csv 追加一行 `read_masked`，不动 Java 代码。

### 3.3 调用方式

```java
String sub = "role:" + currentRealmRole();   // admin / operator / viewer
boolean raw    = enforcer.enforce(sub, "audit_log", "read_raw");
boolean masked = enforcer.enforce(sub, "audit_log", "read_masked");

if (raw)         return rawList();       // admin
else if (masked) return maskedList();    // operator + viewer 共用
else throw new AccessDeniedException("audit_log");
```

一句话：**角色 → 动作 → DTO**，三行分支就够。operator 与 viewer 无需任何特殊判断。

### 3.4 策略热加载（reload 接口）

**问题背景**：Casbin 在启动时把 `policy.csv` 读进内存 model，之后每次 `enforce()` 都查内存，不读磁盘。所以直接改 CSV 文件，运行中的进程**不会感知**，表现为"改了没反应"。

> 常见误解：`autoSave` 只负责把 API 改动**写回**文件，不负责把文件改动**读回**内存。两者是相反方向。

**采用方案：只做 reload 接口，纯接口/文件二选一，不混用。**

```java
@RestController
@RequestMapping("/api/admin/casbin")
public class CasbinAdminController {

    private final Enforcer enforcer;

    @PostMapping("/reload")
    @PreAuthorize("hasRole('admin')")   // 必须 admin only，不能被 operator/viewer 调到
    public Map<String, Object> reload() {
        enforcer.loadPolicy();           // 重读 model.conf + policy.csv
        return Map.of("reloaded", true, "policySize", enforcer.getPolicy().size());
    }
}
```

要点：

1. **必须 admin only**。这个接口等同于权限变更入口，开放给 operator/viewer 等于自己拆掉权限体系。
2. **返回 policySize**，方便确认到底加载到了几行（排查"删了还在生效"最直接的证据）。
3. **不需要重启应用，也不需要重启 Keycloak**。Keycloak 只管发 token 和 realm role，授权映射在应用内的 Casbin，两者解耦。
4. **reload 后不需要用户重新登录**。Casbin 是每次请求实时判定，下一个请求立刻按新策略走；被删掉权限的角色在下一次请求直接 403。
5. **前提是本地没有权限结果缓存**。如果项目里把 `enforce` 结果缓存进了 Redis 或 Caffeine，reload 之外还要清这层缓存，否则仍按旧结果放行。当前方案无此缓存，可忽略。

**操作闭环**（推荐流程）：

```
改 policy.csv → POST /api/admin/casbin/reload → 用 operator/viewer token 验证 403
```

**不选的方案（避免过度设计）**：

| 方案 | 取舍 |
|---|---|
| 重启应用 | 生效但中断服务，demo 期可用，长期不行 |
| FileWatcher / SyncedEnforcer 定时 reload | 文件改动秒级生效，但要多养一个监听线程，且无痕迹可查 |
| policy 存 DB + 管理后台 | 生产级做法，本阶段过度 |

---

## 4. 接口设计

单一接口，一个 URL，内部按角色分支：

```
GET /api/audit/logs?page=0&size=20&action=LOGIN&from=...&to=...
```

- 返回体结构一致（同名字段），只是敏感字段为 `null` 或已截断
- 前端无需感知角色差异，一套渲染逻辑
- operator 与 viewer 调用同一接口、得到同一结果，前端也无需识别是哪一个角色

可选（非必须）：加 `?view=masked` 让 admin 也能预览 operator / viewer 看到的样子，便于自查脱敏效果。**仅 admin 可用**。

---

## 5. 字段脱敏规则（核心表）

以你给的那条 LOGIN 日志为例。「脱敏视图」一列同时适用于 **operator 和 viewer**：

| 字段 | admin（raw） | operator / viewer（masked） | 说明 |
|---|---|---|---|
| `id` | 原样 | 原样 | 非敏感 |
| `occurredAt` | 原样 | 原样 | 需要时间线 |
| `actor` | 原样 | 原样 | demo 需要看到"谁登录了" |
| `actorType` | 原样 | 原样 | 非敏感 |
| `action` | 原样 | 原样 | 非敏感 |
| `targetType` | 原样 | 原样 | 非敏感 |
| `targetId` | 原样 | **截断** | 内含 sessionId，见下 |
| `outcome` | 原样 | 原样 | 非敏感 |
| `source` | 原样 | 原样 | 非敏感 |
| `clientNet` | 原样 | **移除（null）** | 暴露管理员网段 |
| `traceId` | 原样 | **移除（null）** | 可能串联内部链路 |
| `detail.ipAddress` | 原样 | **掩码** | `117.176.187.85` → `117.176.*.*` |
| `detail.clientId` | 原样 | 原样 | 应用标识，低风险，demo 需要 |
| `detail.sessionId` | 原样 | **截断** | 保留前 8 位 + `…` |
| `detail.userId` | 原样 | **截断** | 保留前 8 位 + `…` |

### 脱敏规则集中说明

1. **掩码（IP）**：保留前两段，后两段替换为 `*`。既保留"这是哪个省"的观感，又不能定位具体主机。
2. **截断（UUID / session）**：保留前 8 位（UUID 的 time_low 段，无法反查，也不足以做会话劫持）。展示上仍像"一个真实的技术标识"，demo 观感不受影响。
3. **移除（null）**：`clientNet`、`traceId` 直接置 null，不返回。
4. **targetId 处理**：`kc:LOGIN:1796350495526:9e9de28d-...` 形式，脱敏版只保留 `kc:LOGIN:…`（前缀 + 省略号）。

### 脱敏后的实际返回（operator / viewer 相同）

```json
{
  "id": "e6947109-0d1c-4464-a20c-d569f26c6272",
  "occurredAt": "2026-12-04T02:14:55.526Z",
  "actor": "admin",
  "actorType": "USER",
  "action": "LOGIN",
  "targetType": "AUTH",
  "targetId": "kc:LOGIN:…",
  "outcome": "SUCCESS",
  "source": "KEYCLOAK",
  "clientNet": null,
  "traceId": null,
  "detail": {
    "ipAddress": "117.176.*.*",
    "clientId": "triagedeck-spa",
    "sessionId": "9e9de28d…",
    "userId": "83dc16e6…"
  }
}
```

> 关键设计选择：**这里是白名单构造，不是黑名单擦除。**
> Masked DTO 只有固定字段，新字段默认不会出现，避免"后端新增敏感字段忘了脱敏"。

---

## 6. 代码结构（3 个类，不拆分过度）

```
audit/
  AuditLogController.java        // 已有，加角色分支
  AuditLogMaskService.java       // 新增：raw/masked 两个方法 + 字段工具
  dto/
    AuditLogRawVO.java
    AuditLogMaskedVO.java
admin/
  CasbinAdminController.java     // 新增：POST /casbin/reload 策略热加载（见 3.4）
```

### AuditLogMaskService 核心逻辑

```java
public AuditLogMaskedVO toMasked(AuditLog log) {
    AuditLogMaskedVO vo = new AuditLogMaskedVO();
    vo.setId(log.getId());
    vo.setOccurredAt(log.getOccurredAt());
    vo.setActor(log.getActor());
    vo.setActorType(log.getActorType());
    vo.setAction(log.getAction());
    vo.setTargetType(log.getTargetType());
    vo.setTargetId(maskPrefix(log.getTargetId()));   // 保留前缀段
    vo.setOutcome(log.getOutcome());
    vo.setSource(log.getSource());
    // clientNet、traceId 不 set → 天然为 null

    MaskedDetailVO d = new MaskedDetailVO();
    d.setIpAddress(maskIp(log.getDetail().getIpAddress()));     // 117.176.*.*
    d.setClientId(log.getDetail().getClientId());
    d.setSessionId(truncate(log.getDetail().getSessionId()));   // 前8位+…
    d.setUserId(truncate(log.getDetail().getUserId()));
    vo.setDetail(d);
    return vo;
}
```

三个私有工具方法：`maskIp`、`truncate`、`maskPrefix`，单元测试各 2~3 个用例即可。

> operator 与 viewer 调用的是**同一个方法**，不存在两套脱敏实现。

---

## 7. 实施步骤（按顺序，每步可独立提交）

| # | 步骤 | 产出 | 预估 |
|---|---|---|---|
| 1 | 定义 `AuditLogRawVO` / `AuditLogMaskedVO`（字段严格对齐第 5 节表格） | 两个 DTO | 0.5h |
| 2 | 实现 `AuditLogMaskService`（含 3 个工具方法）+ 单元测试 | service + test | 1h |
| 3 | 在 `AuditLogController` 插入 Casbin 双动作分支（raw / masked / 403） | 分支代码 | 0.5h |
| 4 | 更新 `policy.csv`，给 operator 和 viewer 都授 `read_masked`；确认 Keycloak realm role 映射 | 策略文件 | 0.5h |
| 5 | 联调用例：admin 看原始、operator 看脱敏、viewer 看脱敏、无权限 403、翻页一致 | 手工验证 | 1h |
| 6 | 在 AuditLogController 入口记录一条 `AUDIT_LOG_QUERY` 审计事件 | 一条写日志调用 | 0.5h |
| 7 | 新增 `POST /api/admin/casbin/reload` 策略热加载接口（admin only，见 3.4） | 一个 Controller 方法 | 0.5h |

总计约半天多。第 6 步可选，但成本极低，建议做——查询审计日志本身也该留痕。第 7 步可以说是必须的：没有它，每次调策略都得重启服务，联调阶段非常低效。

---

## 8. 必须验证的 5 条用例

1. **脱敏接口抓包**：分别用 operator 和 viewer 的 token 直接 curl 接口，响应体里搜不到 `117.176.187.85`、完整 sessionId、`clientNet` 值
2. **admin 对照**：同一条日志 admin 能拿到完整字段（验证分支没写反）
3. **两角色一致性**：operator 与 viewer 对同一批数据返回的 JSON 应逐字段相同（验证没有被意外区分）
4. **热加载生效**：注释掉 viewer 的 `read_masked` 行 → 调 reload（返回 policySize 应为 2）→ viewer 下一个请求得 403；恢复该行再 reload，权限回来
5. **权限缺失**：不调 reload、直接删 CSV 时，确认行为符合预期（仍放行），以此向自己证明"文件改动必须配合 reload"

---

## 9. 已知残余风险（接受即可，不必再设计）

- operator / viewer 能看到 **admin 的登录时间线**：这是 demo 可接受的信息暴露，已通过移除 IP/网段/会话降低危害。
- `actor` 名字不做混淆：demo 展示需要可读性；若后续上生产，可改为 `actor_hash` 一行代码切换。
- `clientId` 保留：低风险，且能体现"从哪个前端登录"的展示价值。
- operator 与 viewer 同权意味着**权限面等于把审计可见性给了所有一线人员**，如果后续入职外部人员，应把 `read_masked` 从 viewer 上收回（只改 policy.csv）。

---

## 10. 后续可选增强（现在不做）

- 行级过滤：operator / viewer 只看自己 actor 的行（需要改查询条件，属真正复杂的部分）
- 高危动作对 operator / viewer 隐藏（`ASSIGN_ROLE`、`CLIENT_CONFIG_UPDATE`）
- 按字段敏感度分级的策略表
- 若将来 operator 需要比 viewer 多一点信息，再拆成 `read_masked_l2` 之类的第三档动作

以上都会把"一个分支 + 一个 DTO"变成"动态数据权限"，等 demo 转正或出现合规要求时再做。

> （注：部分内容由豆包 AI 生成）