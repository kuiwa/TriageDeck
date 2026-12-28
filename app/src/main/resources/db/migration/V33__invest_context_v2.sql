-- V33__invest_context_v2.sql
-- 投资助手数据上下文 v2（ADR-0144）：原始日K、指标快照、估值、历史同步状态、
-- 建议完整提示词/上下文快照、AI 投资约束。

-- 原始不复权日 K（不可变）；invest_quote_daily 继续存前复权分析序列
create table if not exists invest_quote_daily_raw (
    symbol      varchar(32) not null,
    trade_date  date not null,
    open        numeric(20, 4) not null default 0,
    high        numeric(20, 4) not null default 0,
    low         numeric(20, 4) not null default 0,
    close       numeric(20, 4) not null default 0,
    prev_close  numeric(20, 4) not null default 0,
    volume      numeric(24, 4) not null default 0,
    amount      numeric(24, 4) not null default 0,
    change_pct  numeric(10, 4) not null default 0,
    source      varchar(32) not null default '',
    fetched_at  timestamptz not null default now(),
    primary key (symbol, trade_date)
);

-- 每日指标快照（长/中/短期指标与基准相对强弱）
create table if not exists invest_quote_indicator (
    symbol           varchar(32) not null,
    trade_date       date not null,
    benchmark_symbol varchar(32) not null default '',
    metrics          jsonb not null default '{}',
    computed_at      timestamptz not null default now(),
    primary key (symbol, trade_date)
);

-- 估值日线（PE/PB/股息率及历史百分位，缺失为 null）
create table if not exists invest_valuation_daily (
    symbol          varchar(32) not null,
    trade_date      date not null,
    pe_ttm          numeric(16, 4) null,
    pb              numeric(16, 4) null,
    dividend_yield  numeric(10, 4) null,
    pe_pct_5y       numeric(10, 4) null,
    pb_pct_5y       numeric(10, 4) null,
    source          varchar(32) not null default '',
    fetched_at      timestamptz not null default now(),
    primary key (symbol, trade_date)
);

-- 历史同步状态（自选“同步历史数据”与后台回补共用）
create table if not exists invest_history_sync (
    symbol        varchar(32) primary key,
    status        varchar(16) not null check (status in ('PENDING', 'RUNNING', 'SUCCESS', 'FAILED')),
    years         int not null default 10,
    qfq_bars      int not null default 0,
    raw_bars      int not null default 0,
    earliest_date date null,
    latest_date   date null,
    last_error    varchar(500) null,
    requested_at  timestamptz not null default now(),
    started_at    timestamptz null,
    finished_at   timestamptz null
);

-- 建议保存实际发送的完整提示词与上下文
alter table invest_advice add column if not exists context_snapshot jsonb not null default '{}';
alter table invest_advice add column if not exists system_prompt_snapshot text not null default '';
alter table invest_advice add column if not exists user_prompt_snapshot text not null default '';
alter table invest_advice add column if not exists data_quality jsonb not null default '{}';
alter table invest_advice add column if not exists long_term_view text not null default '';
alter table invest_advice add column if not exists mid_term_view text not null default '';
alter table invest_advice add column if not exists short_term_view text not null default '';

-- 用户投资约束
alter table invest_ai_setting add column if not exists investment_horizon varchar(16) not null default 'BOTH';
alter table invest_ai_setting add column if not exists risk_tolerance varchar(16) not null default 'MEDIUM';
alter table invest_ai_setting add column if not exists max_single_weight_pct numeric(6, 2) not null default 30;
alter table invest_ai_setting add column if not exists max_drawdown_pct numeric(6, 2) not null default 20;
alter table invest_ai_setting add column if not exists history_years int not null default 10;
