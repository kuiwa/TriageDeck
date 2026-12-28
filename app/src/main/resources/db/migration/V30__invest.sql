-- V30__invest.sql
-- 投资助手（ADR-0143）：自选、持仓流水/汇总、规则、AI 设置、提示词版本、LLM 建议、
-- 决策评估、迭代复盘提案、历史日K/分时、通知与 Webhook 渠道。仅新增，不改现有表。

create table if not exists invest_prompt_version (
    id            uuid primary key,
    owner_id      varchar(255) not null,
    version_no    int not null,
    name          varchar(128) not null,
    system_prompt text not null,
    user_template text not null,
    note          varchar(500) not null default '',
    created_at    timestamptz not null default now(),
    constraint uq_invest_prompt_version unique (owner_id, version_no)
);

create table if not exists invest_ai_setting (
    owner_id                  varchar(255) primary key,
    enabled                   boolean not null default false,
    trigger_on_rule           boolean not null default true,
    auto_iteration_review     boolean not null default false,
    daily_summary_enabled     boolean not null default false,
    daily_summary_time        varchar(5) not null default '15:30',
    cooldown_seconds          int not null default 3600,
    notify_enabled            boolean not null default true,
    model_id                  varchar(64) not null default '',
    active_prompt_version_id  uuid null references invest_prompt_version (id) on delete set null,
    created_at                timestamptz not null default now(),
    updated_at                timestamptz not null default now()
);

create table if not exists invest_watchlist (
    id         uuid primary key,
    owner_id   varchar(255) not null,
    symbol     varchar(32) not null,
    name       varchar(128) not null,
    type       varchar(16) not null check (type in ('STOCK', 'INDEX')),
    sort_order int not null default 0,
    created_at timestamptz not null default now(),
    constraint uq_invest_watchlist unique (owner_id, symbol)
);

create table if not exists invest_trade (
    id               uuid primary key,
    owner_id         varchar(255) not null,
    symbol           varchar(32) not null,
    side             varchar(16) not null check (side in ('BUY', 'SELL', 'ADJUST')),
    quantity         numeric(20, 4) not null check (quantity > 0),
    price            numeric(20, 4) not null default 0 check (price >= 0),
    fee              numeric(20, 4) not null default 0 check (fee >= 0),
    traded_at        timestamptz not null,
    note             varchar(500) not null default '',
    reverses_trade_id uuid null references invest_trade (id),
    quantity_before  numeric(20, 4) null,
    quantity_after   numeric(20, 4) null,
    created_at       timestamptz not null default now()
);

create index if not exists idx_invest_trade_owner_symbol
    on invest_trade (owner_id, symbol, traded_at desc);

create table if not exists invest_position (
    owner_id     varchar(255) not null,
    symbol       varchar(32) not null,
    quantity     numeric(20, 4) not null default 0 check (quantity >= 0),
    avg_cost     numeric(20, 4) not null default 0 check (avg_cost >= 0),
    realized_pnl numeric(20, 4) not null default 0,
    updated_at   timestamptz not null default now(),
    primary key (owner_id, symbol)
);

create table if not exists invest_alert_rule (
    id                uuid primary key,
    owner_id          varchar(255) not null,
    symbol            varchar(32) not null,
    rule_type         varchar(32) not null check (rule_type in (
        'DAILY_CHANGE_PCT', 'PRICE_ABOVE', 'PRICE_BELOW', 'PROFIT_PCT_ABOVE', 'PROFIT_PCT_BELOW')),
    threshold         numeric(20, 4) not null,
    enabled           boolean not null default true,
    cooldown_seconds  int not null default 3600 check (cooldown_seconds >= 0),
    ai_enabled        boolean not null default true,
    last_triggered_at timestamptz null,
    created_at        timestamptz not null default now(),
    updated_at        timestamptz not null default now()
);

create index if not exists idx_invest_rule_owner_enabled
    on invest_alert_rule (owner_id, enabled);

create table if not exists invest_iteration (
    id               uuid primary key,
    owner_id         varchar(255) not null,
    title            varchar(200) not null,
    scope_from       timestamptz not null,
    scope_to         timestamptz not null,
    trigger_type     varchar(16) not null check (trigger_type in ('MANUAL', 'AUTO')),
    status           varchar(16) not null check (status in ('DRAFT', 'REVIEWING', 'APPLIED', 'CLOSED')),
    sample_count     int not null default 0,
    note             varchar(1000) not null default '',
    metrics_baseline jsonb not null default '{}',
    metrics_followup jsonb not null default '{}',
    llm_diagnosis    jsonb not null default '{}',
    llm_retro        jsonb not null default '{}',
    applied_at       timestamptz null,
    followup_due_at  timestamptz null,
    created_at       timestamptz not null default now(),
    updated_at       timestamptz not null default now()
);

create index if not exists idx_invest_iteration_owner
    on invest_iteration (owner_id, created_at desc);

create table if not exists invest_advice (
    id                uuid primary key,
    owner_id          varchar(255) not null,
    symbol            varchar(32) not null,
    trigger_type      varchar(16) not null check (trigger_type in ('RULE', 'MANUAL', 'DAILY')),
    trigger_rule_id   uuid null,
    trigger_price     numeric(20, 4) not null default 0,
    quote_snapshot    jsonb not null default '{}',
    rule_snapshot     jsonb not null default '{}',
    prompt_version_id uuid null references invest_prompt_version (id) on delete set null,
    iteration_id      uuid null references invest_iteration (id) on delete set null,
    action            varchar(16) not null check (action in ('BUY', 'SELL', 'HOLD', 'WATCH', 'AVOID')),
    confidence        numeric(5, 4) not null default 0 check (confidence >= 0 and confidence <= 1),
    summary           text not null default '',
    reasons           jsonb not null default '[]',
    risks             jsonb not null default '[]',
    model             varchar(128) not null default '',
    eval_status       varchar(16) not null default 'PENDING' check (eval_status in ('PENDING', 'EVALUATED')),
    human_label       varchar(16) null check (human_label in ('CORRECT', 'WRONG', 'WATCHING')),
    feedback_note     varchar(1000) null,
    created_at        timestamptz not null default now()
);

create index if not exists idx_invest_advice_owner_created
    on invest_advice (owner_id, created_at desc);
create index if not exists idx_invest_advice_pending
    on invest_advice (eval_status, created_at);

create table if not exists invest_iteration_proposal (
    id             uuid primary key,
    iteration_id   uuid not null references invest_iteration (id) on delete cascade,
    owner_id       varchar(255) not null,
    change_type    varchar(16) not null check (change_type in ('PROMPT', 'RULE')),
    target_id      uuid null,
    current_value  jsonb not null default '{}',
    proposed_value jsonb not null default '{}',
    rationale      text not null default '',
    expected_effect text not null default '',
    risk           text not null default '',
    confidence     numeric(5, 4) not null default 0 check (confidence >= 0 and confidence <= 1),
    status         varchar(16) not null default 'PENDING' check (status in ('PENDING', 'ACCEPTED', 'REJECTED', 'EDITED')),
    decided_at     timestamptz null,
    applied_at     timestamptz null,
    applied_ref    jsonb not null default '{}',
    created_at     timestamptz not null default now()
);

create index if not exists idx_invest_proposal_iteration
    on invest_iteration_proposal (iteration_id);

create table if not exists invest_advice_eval (
    advice_id        uuid not null references invest_advice (id) on delete cascade,
    horizon_days     int not null check (horizon_days in (1, 3, 5, 20)),
    eval_date        date not null,
    end_price        numeric(20, 4) not null,
    return_pct       numeric(10, 4) not null,
    max_runup_pct    numeric(10, 4) not null default 0,
    max_drawdown_pct numeric(10, 4) not null default 0,
    correct          boolean not null,
    created_at       timestamptz not null default now(),
    primary key (advice_id, horizon_days)
);

create table if not exists invest_quote_daily (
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

create table if not exists invest_quote_minute (
    symbol     varchar(32) not null,
    period     varchar(4) not null check (period in ('1', '5')),
    trade_time timestamptz not null,
    open       numeric(20, 4) not null default 0,
    high       numeric(20, 4) not null default 0,
    low        numeric(20, 4) not null default 0,
    close      numeric(20, 4) not null default 0,
    volume     numeric(24, 4) not null default 0,
    amount     numeric(24, 4) not null default 0,
    fetched_at timestamptz not null default now(),
    primary key (symbol, period, trade_time)
);

create table if not exists invest_notify_channel (
    id              uuid primary key,
    owner_id        varchar(255) not null,
    channel_type    varchar(16) not null check (channel_type in ('DINGTALK', 'WECOM', 'SERVERCHAN')),
    name            varchar(128) not null default '',
    endpoint_cipher text not null,
    secret_cipher   text null,
    enabled         boolean not null default true,
    created_at      timestamptz not null default now(),
    updated_at      timestamptz not null default now()
);

create table if not exists invest_notification (
    id          uuid primary key,
    owner_id    varchar(255) not null,
    advice_id   uuid null references invest_advice (id) on delete set null,
    channel     varchar(16) not null check (channel in ('IN_APP', 'BROWSER', 'DINGTALK', 'WECOM', 'SERVERCHAN')),
    title       varchar(200) not null,
    body        text not null default '',
    status      varchar(16) not null default 'PENDING' check (status in ('PENDING', 'SENT', 'FAILED')),
    read_at     timestamptz null,
    retry_count int not null default 0,
    last_error  varchar(500) null,
    created_at  timestamptz not null default now()
);

create index if not exists idx_invest_notification_owner
    on invest_notification (owner_id, created_at desc);
