# ADR-0120 学习中心登录失败/会话失效时自动恢复

- 状态：已实施
- 日期：2026-12-21
- 影响：`frontend/src/learn/userManager.ts`、`frontend/src/learn/api.ts`、`frontend/src/learn/LearnApp.tsx`

## 背景

学习中心偶发出现「登录失败：请返回官网重新进入学习中心，或检查账号是否已获得 learner 角色」（停留在 `/learn/callback?...&code=...`）。排查：
1. Keycloak 日志有 `REFRESH_TOKEN_ERROR ... reason="Token is not active"`（空闲超时/在别处登出后 refresh token 失效）；
2. 回调页失败原因：授权码一次性（刷新回调页/多标签/移动端丢弃 sessionStorage/网络抖动导致重复或失败兑换）、
   state 缺失、或 oidc-client-ts 把 state 存在 localStorage 等；现有代码把回调或 `getUser()` 的任何异常都当成终态错误页，没有恢复路径。

## 决策

1. `userManager.ts`：
   - 新增 `consumeAutoRetry()`/`clearAutoRetry()`：用 `sessionStorage` 限制 60 秒内只自动重新登录一次，避免无限跳转；存储不可用时不自动重试；
   - `completeLearnSigninCallback()` 捕获失败：记录简短 console.warn（不含 token）、`clearStaleState()`，在节流允许时自动 `signinRedirect` 再登录一次并保持 pending（不闪错误页），否则抛出；
   - `signinWithLocaleLearn()` 统一走 `signinRedirectLearn()`，跳转前 `clearStaleState()`；
   - 新增 `recoverLearnSession()`：会话失效时清状态并重新跳转登录（共享节流）。
2. `api.ts`：`accessToken()` 续期失败与 `learnFetch` 401 重试续期失败时触发 `recoverLearnSession()`，随后仍抛 `UNAUTHORIZED`（浏览器将跳转 Keycloak）。
3. `LearnApp.tsx`：登录失败页更新文案并增加「重新登录」按钮。

## 契约/代码改动清单

- `frontend/src/learn/userManager.ts`：自动重试节流、`completeLearnSigninCallback` 恢复逻辑、`signinRedirectLearn`、`recoverLearnSession`
- `frontend/src/learn/api.ts`：续期失败触发恢复
- `frontend/src/learn/LearnApp.tsx`：错误页文案与重新登录按钮

## 测试计划

- `cd frontend && npm run build`
- 手动验证：正常登录不受影响；手动刷新停在 `/learn/callback?code=...` 时自动重新登录一次；在控制台退出登录后学习中心下次请求自动跳转登录；60 秒内不会循环跳转。

## 后果

- 正面：偶发回调失败/空闲超时不再停在死胡同错误页，用户会平滑回到 Keycloak 登录（SSO 未失效时无感）；仍保留 60 秒节流防循环。
- 负面：自动跳转时浏览器地址会短暂变为 Keycloak 登录地址；无 sessionStorage 的环境仍显示错误页并需手动点重新登录。

## 提交记录

- commit-id：ae2cbb8
- 提交信息：`fix(learn): 登录回调失败与会话失效时自动重新登录 [ai-generated]`
