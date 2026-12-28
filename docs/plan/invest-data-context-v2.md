# 投资助手数据上下文 v2：长周期数据落库 + 完整提示词可观测

> 状态：已实施（ADR-0144）
> 目标：把判断所需的长、中、短期数据（行情历史、复权、指标、估值、基准、持仓、历史建议评估）全部落库，
> 生成建议时只读数据库组装上下文发给 LLM；前端可查看每次建议实际发送的完整提示词（system + user + context），
> 便于调整提示词版本并对比效果。以中长期判断为主、兼顾短期波段。

## 1. 现状与缺口

- 现有 `invest_quote_daily` 只回补 2 年日 K（`history-days: 730`），且为前复权，除权除息后历史会变化。
- 生成建议时 `AdviceService` 只发送实时行情 + 当前持仓 + 触发原因，没有任何历史 K 线 / 指标 / 长周期位置 / 估值 / 基准对比。
- 指标每次临时计算，不落库；不同历史区间无法追溯当时看到的数字。
- 仅保存 `prompt_version_id`，未保存本次实际渲染后的 system/user 提示词与原始 context 快照。

## 2. 数据落库设计（PostgreSQL，Flyway V33）

### 2.1 行情历史（原始与复权分离，保证历史不变）

| 表 | 关键列 | 说明 |
|---|---|---|
| `invest_quote_daily` | 主键 `(symbol, trade_date, price_basis)`；`price_basis in ('RAW','QFQ')`；开高低收、前收、成交量、成交额、涨跌幅、source、fetched_at | `RAW` 为不复权原始价（不可变、长期有效）；`QFQ` 为前复权分析序列（除权事件后按窗口刷新，用于指标与画图）。首次添加标的回补 10 年两份数据；交易日 15:35 后补当日；`turnover_rate`（换手率，可选）与 `amount` 尽量补齐 |
| `invest_quote_minute` | 现有结构不变，保留 30 天，仅画分时/手动确认，不进常规上下文 | 按需拉取 |
| `invest_valuation_daily`（新增） | 主键 `(symbol, trade_date)`：`pe_ttm, pb, dividend_yield, pe_percentile_5y, pb_percentile_5y` 等 | 指数/个股/ETF 估值及 5 年百分位；来源 `ValuationProvider` 适配器（东方财富为主，缺失时字段为 null，不阻塞）；每日收盘后更新 |
| `invest_quote_indicator`（新增） | 主键 `(symbol, trade_date)`；见 §2.2 指标列；`computed_at` | 每日收盘后由 `IndicatorComputeService` 计算写入（基于 QFQ 序列），历史建议回看时直接查当日快照 |

### 2.2 指标快照列（长/中/短期一次算好并落库）

- **长期位置**：`pct_rank_3y / pct_rank_5y / pct_rank_10y`（当前收盘在 N 年日线区间中的百分位）、`drawdown_from_high_3y/5y/10y`、`high_52w / low_52w`、`volatility_60d / volatility_250d`（年化）、`max_drawdown_3y/5y`、`return_1y / return_3y / return_5y`、`quarterly_returns`（近 8 季度 JSONB）、`yearly_returns`（近 5 年 JSONB）。
- **中期趋势**：`ma5/ma10/ma20/ma60/ma120/ma250`、`ma20_slope_5d / ma60_slope_20d`、`price_vs_ma20_pct / price_vs_ma60_pct / price_vs_ma250_pct`、`return_20d / return_60d / return_120d / return_250d`。
- **短期波段**：`rsi14`、`macd_dif/macd_dea/macd_hist`、`atr14`、`vol_ratio_20d / vol_ratio_60d`（量比）、`position_in_20d_range_pct`、`amplitude_20d_avg`、`return_5d / return_10d`。
- **基准相对强弱**：`benchmark_symbol`（默认对应宽基：个股→沪深300，创业板→创业板指等可配置），`benchmark_return_20/60/250d`、`relative_strength_20/60/250d`。

### 2.3 建议与提示词快照（可追溯、可复盘）

`invest_advice` 新增列：
- `context_snapshot jsonb`：本次发送给模型的完整上下文 JSON（含数据质量、指标、近期日 K、持仓、约束、历史反馈）。
- `system_prompt_snapshot text`：本次实际使用的 system 提示词。
- `user_prompt_snapshot text`：本次实际渲染后的完整 user 提示词（已替换 `{{context}}` 等占位符）。
- `data_quality jsonb`：历史覆盖年数、是否缺失估值/基准、是否 stale 等。
- 保留 `prompt_version_id`、模型名、触发价、规则快照等现有列。

`invest_ai_setting` 新增用户约束列（随上下文发送）：
- `investment_horizon`（LONG_TERM / SWING / BOTH，默认 BOTH）、`risk_tolerance`（LOW/MEDIUM/HIGH）、`max_single_weight_pct`、`max_drawdown_pct`、`history_years`（默认 10）。

### 2.4 提示词版本管理增强

- 模板支持占位符：`{{context}}`（完整 JSON）、`{{longTerm}}`、`{{midTerm}}`、`{{shortTerm}}`、`{{position}}`、`{{valuation}}`、`{{benchmark}}`、`{{historyFeedback}}`、`{{userNote}}`、`{{dataQuality}}`（未使用的占位符保持原样并在预览提示）。
- 新增 `POST /api/invest/prompt-versions/preview`：用指定标的/当前数据渲染完整 system+user 提示词并返回（不调用模型），用于前端实时预览/修正。
- 提示词版本列表展示差异摘要、最近使用次数、关联建议平均表现（复用统计）。
- 默认提示词升级为 v2：要求模型分“长期位置 / 中期趋势 / 短期波段 / 综合结论”四段分析，必须引用输入中的具体数值，禁止编造未提供的数据，输出 JSON 增加 `longTermView`、`midTermView`、`shortTermView` 字段（保留 action/confidence/summary/reasons/risks/disclaimer 兼容）。

## 3. 数据采集与计算流程（只在后台/收盘后联网）

1. **首次回补**：添加自选或持仓时异步触发 `HistoryBackfillJob`：按 10 年窗口分段调用 Tencent `fqkline`（每段 ≤800 根，按起始日期翻页），写入 `invest_quote_daily` 的 `RAW` 与 `QFQ`；写完后立即计算 `invest_quote_indicator` 与 `invest_valuation_daily`（若 provider 提供）。
2. **每日收盘后 15:35**：更新所有 tracked symbol（自选 ∪ 持仓 ∪ 启用规则涉及标的）当日日线；检测除权除息（前收与库内上一日收盘偏离超阈值）时刷新最近窗口 QFQ；重算最新指标快照；补估值；清理过期分时。
3. **按需兜底**：生成建议时只读 DB；若历史不足（如新标的回补未完成）在 `dataQuality` 标记并异步补拉，不阻塞本次建议（模型可看到“历史数据不足”提示）。
4. **只读上下文**：`AdviceContextBuilder` 从 DB 读取最新报价（行情缓存/当日同步价格）+ `invest_quote_indicator` 快照 + `invest_valuation_daily` + 近 60 根 QFQ 日 K（压缩数组）+ 基准对比 + 持仓（含持仓天数/仓位/成本）+ 用户约束 + 该标的近期建议及评估 + 数据质量，组装 JSON。
5. **Token 预算**：上下文固定上限（默认 ~10k tokens，可配 `app.invest.context-max-chars`）；超过时从最早日 K、长期月度采样、季度列表逐级裁剪，并在 `dataQuality` 标记截断。

## 4. 前端（完整提示词可观测、可修改）

- **建议复盘卡片**：
  - 展示本次使用的提示词版本名；「查看完整提示词」展开显示 `system_prompt_snapshot`、`user_prompt_snapshot`（实际发送的渲染结果）与 `context_snapshot` 折叠 JSON；
  - 新增长期/中期/短期结论区块（来自建议 JSON 新字段）。
- **提示词管理页**：
  - 编辑器提供占位符提示与“预览渲染结果”按钮（调用 preview 接口，选标的，展示完整 system+user+context）；
  - 版本对比：并排查看两个版本提示词差异与各自统计表现；一键设为当前、复制完整提示词。
- **AI 设置页**：新增投资期限（中长期/波段/兼顾）、风险承受、单票仓位上限、最大回撤、历史年数等约束配置。
- **指标详情（可选）**：行情详情页展示长期位置百分位、均线、RSI/MACD、估值百分位等，与 LLM 看到的数据一致。

## 5. 接口变更

- 新增 `GET /api/invest/instruments/{symbol}/snapshot?date=`：返回该标的指标/估值/长期位置快照（前端展示与调试）。
- 新增 `POST /api/invest/prompt-versions/preview`：预览渲染提示词。
- `GET /api/invest/advice` / `/advice/{id}` 返回 `systemPromptSnapshot`、`userPromptSnapshot`、`contextSnapshot`、`dataQuality`、`longTermView` 等（旧记录为空）。
- `GET/PUT /api/invest/ai-setting` 扩展投资约束字段。
- OpenAPI 同步，契约文档与 ADR 更新（新 ADR 0144）。

## 6. 测试计划

- 单元：指标计算（固定 fixture 验证 MA/RSI/MACD/ATR/百分位/回撤/波动率/相对强弱）、上下文构建与 Token 裁剪、数据质量标记、提示词占位符渲染、新 JSON 解析兼容。
- 集成（Testcontainers）：V33 迁移、首次回补写入 RAW/QFQ 幂等、指标快照写入、建议保存完整提示词快照、预览接口。
- 前端：typecheck + build；提示词预览与快照展示组件。
- 推送前 `local-pipeline-test`，部署后线上用真实标的验证上下文完整性与耗时。

## 7. 实施顺序

1. V33 迁移与领域/仓储扩展（RAW/QFQ、指标表、估值表、建议快照列、设置列）。
2. 历史回补升级为 10 年（RAW+QFQ 翻页）、收盘后增量、指标/估值计算落库。
3. `AdviceContextBuilder` + 新提示词模板 v2 + 建议保存完整快照。
4. 前端提示词预览/完整快照展示、AI 约束设置、建议多周期结论展示。
5. 文档/ADR/测试/部署验证。
