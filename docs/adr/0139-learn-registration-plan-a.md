# ADR-0139 错题整理注册减负（方案 A：邮箱即用户名，仅填邮箱与密码）

- 状态：已实施
- 日期：2026-12-22
- 影响：Keycloak realm 配置、`keycloak-init` 初始化脚本、错题整理前端登录门与显示名
- 依赖：ADR-0037（学习中心与 Keycloak 自助注册）、ADR-0040（guest 不继承 learner）、ADR-0137（对外文案去教育化）

## 背景

错题整理面向家长与教师，新用户注册当前需要填写用户名、邮箱、名、姓、密码五项，进入后再填写成员档案、年级、教材等信息。为降低注册门槛，先做改动最小、风险最低的方案 A：邮箱即用户名，注册表单只保留邮箱与密码，昵称默认取邮箱前缀。

完整方案对比见 [docs/plan/learn-registration-simplification.md](../plan/learn-registration-simplification.md)。

## 决策

1. **邮箱即用户名**：`keycloak/realm-export.json` 与 `keycloak-init` 中的 `registrationEmailAsUsername` 由 `false` 改为 `true`。
2. **精简 User Profile**：`keycloak-init` 通过 `kcadm update users/profile` 把 realm User Profile 覆盖为仅包含 `username` 与 `email`（必填），去掉 `firstName`、`lastName`，注册页只渲染邮箱、密码与确认密码。
3. **昵称兜底**：错题整理前端新增 `profileDisplayName()`，按 `given_name → name → preferred_username（去掉 @ 域名）→ email（去掉 @ 域名）` 取显示名；自助注册用户默认显示邮箱前缀。
4. **登录门提示**：登录门增加「注册仅需邮箱和密码。」，不新增表单字段。
5. **角色与权限不变**：新用户仍通过 `default-roles-triagedeck` 获得 `learner`；`guest` 不继承 `learner` 的规则保持不变（ADR-0040）。
6. **不新增依赖、不改后端接口与数据库结构**。

## 契约/代码改动清单

- `docs/plan/learn-registration-simplification.md`：方案对比与实施计划
- `keycloak/realm-export.json`：`registrationEmailAsUsername=true`
- `docker-compose.yml`（`keycloak-init`）：既有 realm 同步 `registrationEmailAsUsername=true`，并覆盖 User Profile（仅 username/email）
- `frontend/src/learn/LearnApp.tsx`：`profileDisplayName()` 兜底、登录门提示
- `frontend/src/learn/learn.css`：登录门提示样式

## 部署修复（2026-12-22）

首次部署后 live realm 的 user profile 仍包含 `firstName`/`lastName`：`kcadm update users/profile` 报
`Invalid json representation for UPGroup. Unrecognized field "attributes"`，`keycloak-init` 未中断但同步失败。
已从 `docker-compose.yml` 的 profile patch 移除 `UPGroup.attributes`（并移除 `annotations`），
同步失败改为 `exit 1` 显式报错；随后在服务器手工执行同一 patch 验证通过，live user profile 只保留 `username` 与 `email`。

## 测试计划

- `cd frontend && npm run build`（类型检查 + 生产构建）
- `python3 -m json.tool keycloak/realm-export.json` 校验 JSON
- 部署/本地运行 `./scripts/sync-keycloak-client.sh` 或 `./scripts/deploy-server.sh` 后检查 `keycloak-init` 输出 `user profile synced: email + password only`
- 手工：错题整理登录门点击「注册新账号」→ Keycloak 注册页只显示邮箱、密码、确认密码；注册成功后顶栏显示邮箱前缀；新用户拥有 `learner` 角色；`admin/operator/viewer/guest` 登录正常，`guest` 无 `learner`

## 替代方案

- 方案 B（渐进式引导与默认档案）：需要后端组合接口与默认值策略，另行评估。
- 方案 C/D/E（第三方登录、验证码免密、邀请码）：依赖企业主体、备案或外部服务，不纳入本次。

## 后果

- 正面：注册输入从 5 项降到 2 项（邮箱 + 密码），无需新增依赖或改动后端。
- 负面：注册页不再收集姓名（如有需要可在个人中心或档案里补充）；User Profile 覆盖后，Keycloak 账户中心的名/姓字段也被移除；既有已注册用户数据不受影响，但新用户 `firstName` 为空。

## 提交记录

- commit-id：（待回填）
- 提交信息：`feat(auth): 精简错题整理注册表单为邮箱和密码 [ai-generated]`
