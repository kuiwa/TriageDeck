# ADR-0040 游客账号不得继承 learner 角色

- 状态：已实施（仓库侧；随下一次部署由 keycloak-init 生效）
- 日期：2026-12-11
- 影响：`docker-compose.yml`（`keycloak-init`）、Keycloak 中 `guest` 用户的角色映射
- 依赖：ADR-0037（学习中心与 `learner` 角色）、ADR-0039（教材导入）

## 背景

验证 ADR-0039 的 `/api/learn/capabilities` 时，用**公开的游客账号**（凭据写在
`/runtime-config.js` 里，任何人都能读到）取到 access token，实测：

```
GET https://learn.kevivian.com/api/learn/capabilities → 200 {"canCurate":false}
GET https://learn.kevivian.com/api/learn/textbooks   → 200 [...]
```

解码该 token 的 realm 角色：

```
['viewer', 'offline_access', 'learner', 'default-roles-triagedeck', 'uma_authorization']
```

`learner` 并不在 guest 用户的显式角色里，而是由复合角色 `default-roles-triagedeck` 带出来的：
ADR-0037 §6 为了让自助注册开箱即用，把 `learner` 加进了该 realm 的默认角色，而 guest 用户也持有
`default-roles-triagedeck`。

后果：**任何人都能用游客账号在学习中心建任务、上传图片**（`learn:write`），
与 ADR-0037 §6「guest / viewer 没有 learn 权限」的直接冲突，也与 ADR-0039
「普通用户只能上传自己的照片」的边界不符——游客是**共享**账号，上传内容对所有游客可见，
且没有归属人可追溯。

## 决策

在 `keycloak-init` 中把 guest 用户从 `default-roles-triagedeck` 上摘除，只保留显式的 `viewer`：

```sh
kcadm remove-roles -r "$REALM" --uusername guest --rolename default-roles-triagedeck
```

理由：

1. **只删 `learner` 无效**——它是复合角色的成员，用户仍会通过 composite 得到它；
2. **不能把 `learner` 移出默认角色**——自助注册就靠它，否则新用户进不了学习中心；
3. guest 只需要 `viewer`（控制台只读）。`view-profile`/`manage-account`/`offline_access`
   对游客无实际用途，摘除后控制台读权限不受影响。

该命令幂等且失败不阻塞（`|| true`），随每次部署执行；已存在的 realm 也会被纠正。

## 契约 / 代码改动清单

| 文件 | 改动 |
|---|---|
| `docker-compose.yml`（`keycloak-init`） | 增加 guest 摘除默认角色的幂等步骤 |
| `docs/adr/0037-learn-center-and-textbook-rag.md` | §6 补充「默认角色带来的坑」与指向本文 |

**无**应用代码、Casbin 策略、接口契约改动：`learner` 的权限本身仍然是正确的，
错的是「谁拿到了这个角色」。

## 测试计划

1. 部署后取 guest token，解码 `realm_access.roles`，断言**不含** `learner`。
2. `GET /api/learn/capabilities` 用 guest token → 403（缺 `learn:read`）。
3. `GET /api/learn/textbooks` 用 guest token → 403。
4. 回归：guest 仍能读告警与审计（`viewer` 生效）；admin 仍能 `curate`。

## 替代方案

- **只删 `learner` 直接角色**：无效，见 §决策 1。
- **把 `learner` 移出默认角色，改用「注册后必填动作」分配角色**：需要自定义认证流程与
  required action，改动远大于收益，且要改 realm 配置与前端。
- **在 Casbin 里按用户名 ban 掉 guest**：把身份硬编码进授权策略，后续换游客账号就失效，拒绝。
- **在服务层拒绝 `viewer` 的 learn 请求**：`viewer` 是业务角色，未来可能有人同时需要两者，
  会引入隐性规则；角色映射层修正更干净。
- **取消游客登录**：产品决定，超出本任务范围。

## 后果

- 正面：公开的游客凭据不再具备学习中心写权限；上传存储与任务归属不再能匿名污染；
  ADR-0037 的权限意图与实际行为重新一致。
- 负面：guest 无法再访问学习中心（本来就不该访问）；若将来要让游客浏览教材，
  需要新增只读的 `learn:read` 授予，而不是恢复默认角色。
- 未处理：`admin`/`operator` 同样通过默认角色获得 `learner`，属预期（员工账号）。

## 提交记录

- commit-id：`481afe0`
- 提交信息：`fix(keycloak): 游客账号不再继承 learner，避免公开凭据获得学习中心写权限 [ai-generated]`
