# 任务记录：控制台全量中英文

- 日期：2026-12-07
- 范围：控制台全部页面 + 后端可见文案 + Keycloak 登录页语言跟随；落地页基座不动。

## 1. 本任务给模型读了什么

- `AGENTS.md`
- `frontend/src/shared/i18n/**`、`frontend/src/App.tsx`、`frontend/src/features/**`
- `frontend/src/shared/api/**`、`frontend/src/shared/mockData.ts`
- `platform` / `security` / `alert` / `audit` / `ai` 的 Controller、`ApiError` 与异常处理器
- `ai/src/main/java/com/triagedeck/ai/AiGateway.java`、`RelativeTimeResolver.java`
- `docs/02b-contract.md §0.3`、`keycloak/realm-export.json`

## 2. 一次通过还是返工

- 方案阶段：确认覆盖范围（前后端）、切换入口（顶栏）、mock 数据翻译。
- 实现阶段：
  - 前端 `typecheck` 一次通过；`build` 通过。
  - 后端 `AiGatewayTest` 因 `toFilterJson` 新增 `Locale` 参数编译失败，补旧签名重载后通过（未改测试断言）。
  - 模块测试 `:platform :alert :audit :ai :security` 全绿；新增 `MessagesTest`、`WeatherErrorMessagesTest` 与英文相对时间用例。

## 3. 人工改了什么

- 无（待评审）。
- 修复 CI：`Messages` 使用 `ResourceBundle.Control.getNoFallbackControl`，不再回退到 JVM 默认 Locale（CI runner 默认 en，导致请求中文却拿到英文）。已用 `-Duser.language=en` 复现并验证修复。

## 4. 已知边界

- 已落库数据不翻译：告警正文、清除原因、天气日报正文。
- 上游诊断文本（Open-Meteo 逐城市失败原因、weather collect 的 `reason`）保留原样。
- Keycloak 生产 realm 需同步开启 i18n；若该版本缺少 `zh-CN` 文案会自动回退。
