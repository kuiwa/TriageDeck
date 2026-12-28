# LLD 07：投资助手（invest）

## 1. 概述

独立模块 `:invest`（包根 `com.triagedeck.invest`），独立子域 `invest.kevivian.com`。依赖仅 `platform`、`security`；AI 通过 `platform.model.ModelGateway`。前端第 5 个 Vite 入口，复用 shared OIDC/apiFetch/TanStack Query 与手写 CSS。

## 2. 包结构

```text
com.triagedeck.invest
├── api           Controller、DTO(record)、异常处理
├── config        InvestProperties、InvestConfiguration
├── domain        InvestException、InvestRecords
├── provider      QuoteProvider、Quote、Bar、Instrument、Eastmoney/Sina/Tencent/Mock
├── market        InstrumentCatalog、QuoteCollector、MarketCalendar、TradingSession
├── repo          JdbcTemplate 仓库（按领域拆分）
├── service       WatchlistService、PortfolioService、PortfolioCalculator、RuleService、RuleEvaluator、
│                 AdviceService、AdviceParser、EvaluationService、AnalyticsService、IterationService、
│                 NotificationService、WebhookSender、NotifyCrypto、AdminUserService、KeycloakAdminClient
```

- Controller 只做权限注解、参数校验与委派；事务只在 service public 方法。
- 规则命中用单条 SQL 条件更新 `last_triggered_at` 原子去重。
- LLM/Webhook/Keycloak 调用不在数据库事务内；失败记录状态并降级。

## 3. 行情

- `QuoteCollector`：`@Scheduled` 交易时段批量拉取自选/持仓标的 → 内存缓存（TTL 30s）→ 评估规则；非交易时段不轮询；单标的失败隔离。
- `HistoryCollector`：首次加标的异步回补近 2 年日 K（Eastmoney kline 前复权 fqt=1）；交易日 15:30 后补当日线；分时按需缓存 30 天。
- 适配器只拼请求/校验/裁剪；固定供应商主机，禁止任意目标 URL。

## 4. 持仓

- `PortfolioCalculator` 纯函数：BUY 移动加权平均、SELL 结转已实现盈亏、ADJUST 按目标数量重算（保持原成本价，差额记 0 价调整），撤销生成反向补偿流水。
- 卖出数量不得超过持仓；所有写操作带 `owner_id`。

## 5. 建议与迭代

- `AdviceService`：组装快照 + 持仓 + 规则 → `ModelGateway.completeJson` → `AdviceParser` 严格校验（动作枚举、置信度 0-1、必要字段）→ 写 `invest_advice`；失败写降级记录（`WATCH` + 规则文本）。
- `EvaluationService`：每日 16:00 及手动，按 T+1/3/5/20 用 `invest_quote_daily` 计算收益/最大涨跌/正确性，写 `invest_advice_eval`。
- `IterationService`：汇总窗口内建议、评估、人工反馈、统计、当前提示词/规则 → LLM 输出 `{diagnosis, patterns, proposals[]}` → 写 `invest_iteration` + 多条 `invest_iteration_proposal`；应用时生成新提示词版本或更新规则并保存 `applied_ref` 快照；`rollback` 恢复快照；`retro` 用后续窗口统计让 LLM 评论。

## 6. 通知

- 站内通知写 `invest_notification`；`SseHub` 按 `owner_id` 维护 `SseEmitter`，事务提交后推送。
- Webhook 渠道地址/密钥用 AES-GCM 加密（密钥来自 `app.invest.secret-key`）；接口返回脱敏；测试/触发发送记状态与重试。

## 7. 准入

- `SecurityConfig` 放行 `/invest/**` 静态资源；`/api/invest/**` 需认证，Casbin 角色 `invest-user`/`invest-admin`。
- 管理接口 `@RequirePermission(obj="invest", act="manage_users")`；`AdminUserService` 调 Keycloak Admin REST（client_credentials，最小权限服务账号）；未配置返回 503；临时密码一次性返回、不落库不落日志。

## 8. 配置

```yaml
app.invest:
  site-url: ${APP_INVEST_URL:https://invest.kevivian.com}
  quote:
    enabled: ${INVEST_QUOTE_ENABLED:true}
    provider-order: eastmoney,sina,tencent
    poll-interval: 5s
    cache-ttl: 30s
    request-timeout: 5s
    history-days: 730
    minute-retention-days: 30
  secret-key: ${INVEST_SECRET_KEY:}
  keycloak:
    base-url: ${KC_ADMIN_BASE_URL:http://localhost:8081}
    realm: triagedeck
    client-id: triagedeck-invest-provisioner
    client-secret: ${INVEST_PROVISIONER_SECRET:}
```

## 9. 测试

单元 + ArchUnit + Testcontainers 集成；前端 `npm run build`；推送前 `local-pipeline-test`。
