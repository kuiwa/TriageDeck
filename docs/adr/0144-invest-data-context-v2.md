# ADR-0144 投资助手数据上下文 v2：长周期数据落库与完整提示词可观测

- 状态：已实施
- 日期：2026-12-29
- 影响：`V33__invest_context_v2.sql`、`invest` 行情/指标/估值/建议模块、`frontend/src/invest`
- 关联：ADR-0143（投资助手一期）

## 背景

一期生成建议时仅发送实时行情与当前持仓，缺少历史区间数据与长周期位置判断；历史日 K 仅保留 2 年前复权，且除权后历史会变化；前端无法看到每次实际发送给大模型的完整提示词，难以迭代提示词版本。用户要求：

1. 判断所需的长/中/短期数据全部落库，生成建议时只读数据库组装上下文，不每次联网下载；
2. 历史数据不可变（原始价与复权价分离）；
3. 前端可查看完整提示词（system + user + context），并可预览修改后的提示词；
4. 以中长期为主、兼顾短期波段；
5. 自选加入个股后可点击“同步历史数据”落库。

## 决策

1. **原始与复权分离**：新增 `invest_quote_daily_raw`（不复权原始日 K，不可变）；`invest_quote_daily` 继续保存前复权分析序列（用于指标与画图）。首次添加自选/持仓异步回补 10 年（腾讯日 K 分段翻页），交易日收盘后增量补当日线。
2. **指标快照落库**：新增 `invest_quote_indicator`，每日收盘后计算并保存长/中/短期指标（3/5/10 年价格百分位、距高点回撤、52 周高低、年化波动率、最大回撤、年度/季度收益、MA5/10/20/60/120/250、均线斜率、20/60/120/250 日涨跌幅、RSI14、MACD、ATR14、量比、20 日区间位置、振幅、相对基准强弱）。生成建议只读当日快照，不临时重算。
3. **估值落库**：新增 `invest_valuation_daily`（PE/PB/股息率及历史百分位，缺失为 null），通过 `ValuationProvider` 适配器（腾讯估值字段）收盘后写入。
4. **手动同步**：新增 `invest_history_sync` 记录同步状态；自选卡片提供“同步历史”按钮（`POST /api/invest/instruments/{symbol}/sync-history`）与状态查询；添加自选自动触发一次同步。
5. **上下文构建**：`AdviceService` 组装 `symbol/name/quote/indicators/longTerm/midTerm/shortTerm/benchmark/valuation/recentDailyBars/position/constraints/historyFeedback/dataQuality`，超长时按规则裁剪近期日 K/指标并标记截断；不再包含任何写操作。
6. **完整提示词快照**：`invest_advice` 新增 `context_snapshot`、`system_prompt_snapshot`、`user_prompt_snapshot`、`data_quality`、`long_term_view`、`mid_term_view`、`short_term_view`；每次建议保存实际渲染发送的完整提示词与上下文，供复盘与迭代对比。默认提示词升级为 v2（四段分析：长期位置/中期趋势/短期波段/综合结论），模板支持 `{{context}}`、`{{longTerm}}`、`{{midTerm}}`、`{{shortTerm}}`、`{{valuation}}`、`{{benchmark}}`、`{{position}}`、`{{historyFeedback}}`、`{{dataQuality}}`、`{{userNote}}` 占位符。
7. **提示词预览**：`POST /api/invest/prompt-versions/preview` 用当前数据库上下文渲染完整 system+user 提示词并返回，不调用模型、不写建议记录；前端提示词管理页可输入标的实时预览、展开上下文 JSON。
8. **用户投资约束**：`invest_ai_setting` 新增 `investment_horizon`、`risk_tolerance`、`max_single_weight_pct`、`max_drawdown_pct`、`history_years`，随上下文发送并在 AI 设置页配置。

## 契约/代码改动清单

- `app/src/main/resources/db/migration/V33__invest_context_v2.sql`（4 张新表 + 建议/设置列扩展）
- `invest`：`QuoteProvider.historyDailyRaw`、`TencentQuoteAdapter` 翻页与原始 K、`ValuationProvider`/`TencentValuationAdapter`、`IndicatorService`、`HistorySyncService`、`AdviceService`/`AdviceParser`/`AdviceViews`、`MarketController`、`SettingsController`、`SettingsService`、仓储扩展
- `frontend/src/invest`：自选“同步历史”、AI 约束设置、提示词预览、建议多周期结论与完整提示词快照展示
- `app/src/main/resources/application.yaml`：`history-days` 默认 3650、`context-max-chars`

## 测试计划

- 单元：`IndicatorServiceTest`（长/中/短期指标计算）、`AdviceParserTest`（多周期字段）、`QuoteCollectorTest`
- 集成：`InvestMigrationIT` 覆盖 V33 新表；线上真实标的同步、指标快照与建议快照验证
- 前端：`npm run build`；推送前 `local-pipeline-test`

## 替代方案

- 每次生成建议时临时联网拉历史数据：慢且重复、受上游限流，不采用。
- 仅保存前复权序列：除权后历史指标会漂移，无法复盘当时看到的数字，不采用。
- 只保存 prompt_version_id 不保存渲染结果：提示词修改后历史建议无法还原当时输入，不采用。

## 后果

- 正面：建议上下文完整、可解释、可复盘；历史数据只下载一次，长期离线可用；提示词迭代可对比。
- 负面：新增 4 张表与后台同步任务；首次 10 年回补需要时间（异步，必要时前端可手动同步）；估值字段依赖腾讯字段，ETF/部分指数可能缺失。

## 提交记录

- commit-id：832f733（初始实现）；后续小修见本文件下方
- 提交信息：`feat(invest): 长周期数据落库、多周期上下文与完整提示词快照 [ai-generated]`
