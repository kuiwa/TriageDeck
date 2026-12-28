# 投资助手一期契约（v1）

> 字段级实现以 `app/src/main/resources/db/migration/V30__invest.sql` 与 `docs/api/openapi.yaml` 为准；错误统一 `{"code","message","traceId"}`；时间 ISO-8601 UTC + `Instant`/`timestamptz`；数量/金额 `BigDecimal`/`numeric`。

## 1. 枚举

- `InstrumentType`：`STOCK`、`INDEX`
- `TradeSide`：`BUY`、`SELL`、`ADJUST`
- `RuleType`：`DAILY_CHANGE_PCT`、`PRICE_ABOVE`、`PRICE_BELOW`、`PROFIT_PCT_ABOVE`、`PROFIT_PCT_BELOW`
- `AdviceAction`：`BUY`、`SELL`、`HOLD`、`WATCH`、`AVOID`
- `AdviceTriggerType`：`RULE`、`MANUAL`、`DAILY`
- `EvalStatus`：`PENDING`、`EVALUATED`
- `HumanLabel`：`CORRECT`、`WRONG`、`WATCHING`
- `IterationStatus`：`DRAFT`、`REVIEWING`、`APPLIED`、`CLOSED`
- `ProposalChangeType`：`PROMPT`、`RULE`
- `ProposalStatus`：`PENDING`、`ACCEPTED`、`REJECTED`、`EDITED`
- `NotifyChannelType`：`IN_APP`、`BROWSER`、`DINGTALK`、`WECOM`、`SERVERCHAN`
- `NotifyStatus`：`PENDING`、`SENT`、`FAILED`

## 2. 表（V30 的 14 张 + V33 的 4 张：invest_quote_daily_raw / invest_quote_indicator / invest_valuation_daily / invest_history_sync）

见 `V30__invest.sql`；管理审计扩展见 `V31__audit_invest_actions.sql`。所有用户业务表带 `owner_id`（JWT `sub`）；`invest_quote_daily` / `invest_quote_minute` 全局共享。`invest_advice` 的 `quote_snapshot`/`rule_snapshot`/`reasons`/`risks` 为 JSONB；`invest_iteration.metrics_baseline`/`metrics_followup`/`llm_diagnosis`/`llm_retro` 为 JSONB。

## 3. 接口（`/api/invest`）

所有接口需 Bearer + `invest:read` 或 `invest:write`；管理接口需 `invest:manage_users`。

| 方法 | 路径 | 说明 |
|---|---|---|
| GET | `/me` | 当前用户角色/权限/是否开通 |
| GET | `/instruments/search?keyword=` | 标的搜索 |
| GET | `/quotes?symbols=a,b` | 批量实时行情 |
| GET | `/history?symbol=&period=daily\|minute1\|minute5&from=&to=` | 历史 K 线/分时 |
| POST | `/instruments/{symbol}/sync-history` | 手动同步近 10 年历史数据（RAW+前复权）并计算指标/估值 |
| GET | `/instruments/{symbol}/sync-status` | 历史同步状态 |
| GET | `/instruments/{symbol}/snapshot` | 最新指标快照与估值 |
| POST | `/prompt-versions/preview` | 渲染完整 system+user 提示词（不调用模型） |
| GET/POST/PATCH/DELETE | `/watchlist` `/watchlist/{id}` | 自选 |
| GET | `/portfolio` `/positions` | 组合总览 / 持仓 |
| GET/POST | `/trades`；POST `/trades/{id}/reverse` | 流水 / 撤销补偿 |
| POST | `/positions/adjust`；DELETE `/positions/{symbol}` | 调整数量 / 移除持仓 |
| GET/POST/PATCH/DELETE | `/rules` `/rules/{id}` | 规则 |
| GET/PUT | `/ai-setting` | AI 设置 |
| GET/POST/PATCH/DELETE | `/prompt-versions`；POST `/prompt-versions/{id}/activate` | 提示词版本 |
| POST | `/advice/analyze`；GET `/advice` `/advice/{id}`；POST `/advice/{id}/feedback` | 建议/人工反馈 |
| GET | `/analytics/advice-performance` | 胜率/收益统计 |
| GET/POST | `/iterations`；GET `/iterations/{id}` | 迭代复盘 |
| POST | `/iterations/{id}/proposals/{pid}/decide`、`/apply`、`/rollback`、`/retro` | 提案决策/应用/回滚/复盘评论 |
| GET/POST/PATCH/DELETE | `/notify-channels`；POST `/notify-channels/{id}/test` | Webhook 渠道 |
| GET | `/notifications`；POST `/notifications/{id}/read` `/notifications/read-all`；GET `/notifications/stream` | 通知与 SSE |
| GET/POST | `/admin/users`；POST `/admin/users/{id}/disable` `/reset-password` | 管理员用户管理 |

## 4. 错误码

`INVEST_VALIDATION_FAILED`(400)、`INVEST_NOT_FOUND`(404)、`INVEST_CONFLICT`(409)、`INVEST_FORBIDDEN`(403)、`INVEST_UPSTREAM_UNAVAILABLE`(503)、`INVEST_KEYCLOAK_UNAVAILABLE`(503)。

## 5. 权限（Casbin）

`invest` 动作：`read`、`write`、`manage_users`。`invest-user` 拥有 `read`/`write`；`invest-admin` 与 `admin` 拥有全部；guest/learner/其他领域角色无 `invest` 权限。
