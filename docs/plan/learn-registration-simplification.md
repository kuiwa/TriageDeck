# 错题整理（学习中心）注册减负计划

- 日期：2026-12-22
- 状态：方案 A 本次实施；方案 B–E 备选
- 关联：ADR-0037（学习中心/Keycloak 自助注册）、ADR-0137（对外文案去教育化）、ADR-0139（本次决策）

## 1. 背景

新用户进入错题整理时，当前要连续填写两类信息：

1. **Keycloak 注册表单**：用户名、邮箱、名、姓、密码；
2. **错题整理页面**：成员档案、年级、学科、出版社、教材版本等。

「学习中心」已更名为「错题整理」，定位为家长与教师使用的题目整理辅助工具。注册环节仍然偏重，目标是在不新增依赖、不引入第三方登录资质的前提下，先降低注册表单的输入成本。

## 2. 现状输入项

| 阶段 | 输入项 | 是否必填 | 说明 |
|---|---|---|---|
| Keycloak 注册 | 用户名 | 是 | 可改为邮箱即用户名 |
| Keycloak 注册 | 邮箱 | 是 | 用于登录标识 |
| Keycloak 注册 | 名 / 姓 | 是 | 默认 User Profile 要求 |
| Keycloak 注册 | 密码 / 确认密码 | 是 | 必须保留 |
| 错题整理 | 成员姓名、年级、学科、出版社、版本 | 按需 | 进入后在档案里填写 |
| 错题整理 | 角色 | 默认 learner | 来自 `default-roles-triagedeck` |

## 3. 备选方案对比

| 方案 | 做法 | 额外依赖/审批 | 输入成本 | 风险/成本 |
|---|---|---|---|---|
| **A（本次实施）** | Keycloak 设置邮箱即用户名，User Profile 去掉名/姓，只保留邮箱与密码；昵称默认取邮箱前缀；角色默认 `learner` | 无 | 低（2 项） | 低，仅改 Keycloak 配置与前端展示兜底 |
| B | 渐进式引导与默认档案；注册后自动建默认成员档案，年级/学科稍后补 | 后端组合接口 | 低 | 中，需要接口与数据默认值策略 |
| C | 第三方账号一键注册（微信/Google/Apple） | 企业主体、备案、开放平台、Keycloak IdP | 极低 | 高，需备案/资质与 Keycloak SPIs |
| D | 邮箱/短信验证码免密注册 | Keycloak Admin API、短信/邮件服务商 | 低 | 高，安全与运维成本 |
| E | 邀请/班级码加入 | 邀请表与加入接口 | 极低 | 中，依赖已有用户先建班级 |

本次选择 **A**：改动最小、可立即上线，是后续 B 的基础。

## 4. 方案 A 实施计划

1. **Keycloak realm 配置**
   - `keycloak/realm-export.json`：`registrationEmailAsUsername` 改为 `true`；
   - `docker-compose.yml` 的 `keycloak-init`：既有 realm 同步 `registrationEmailAsUsername=true`。
2. **User Profile 精简**
   - `keycloak-init` 调用 `kcadm update users/profile` 覆盖为只保留 `username` 与 `email` 属性，
     去掉 `firstName` / `lastName`，注册页只渲染邮箱与密码（用户名由邮箱自动生成）。
3. **昵称兜底**
   - 错题整理顶栏显示名改为：`given_name` → `name` → `preferred_username`（非邮箱时）→ 邮箱前缀；
   - 自助注册用户的 `preferred_username` 即邮箱，因此默认显示邮箱 `@` 前的部分。
4. **登录门提示**
   - 登录门提示「注册仅需邮箱和密码」，不新增其他表单。
5. **角色**
   - 沿用 `keycloak-init` 已配置的 `learner` 默认角色，不新增角色；已检查 guest 不继承 learner（ADR-0040）。
6. **文档**
   - 本计划文档；ADR-0139；ai-log。

## 5. 改动清单

- `keycloak/realm-export.json`
- `docker-compose.yml`（`keycloak-init` 命令）
- `frontend/src/learn/LearnApp.tsx`（登录门提示、显示名兜底）
- `frontend/src/learn/learn.css`（提示样式如需）
- `docs/plan/learn-registration-simplification.md`
- `docs/adr/0139-learn-registration-plan-a.md`
- `docs/ai-log/ADR-0139.md`

## 6. 验收

- `cd frontend && npm run build` 通过；
- `./scripts/sync-keycloak-client.sh` 或部署时 `keycloak-init` 执行成功，日志输出 user profile 同步成功；
- 手工：从错题整理登录门点击「注册新账号」→ Keycloak 注册页只显示邮箱、密码与确认密码；注册成功后顶栏昵称显示邮箱前缀；新用户拥有 `learner` 角色；
- 回归：演示账号 `admin/operator/viewer/guest` 登录与权限不受影响；`guest` 仍无 learner。

## 7. 非目标

- 不实现第三方登录、验证码登录、邀请码；
- 不自动创建成员档案/年级（方案 B 另行评估）；
- 不自助注销账号（法务页面已说明人工渠道）；
- 不改接口契约与数据库。
