-- V20__learn_setting.sql
-- 学习中心全局设置（ADR-0086：OCR 退化重试次数，默认 1）
create table if not exists learn_setting (
    key        text primary key,
    value      text not null,
    updated_at timestamptz not null default now()
);

insert into learn_setting (key, value)
values ('ocr_retries', '1')
on conflict (key) do nothing;
