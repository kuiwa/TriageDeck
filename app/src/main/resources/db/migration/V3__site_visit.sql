-- V3__site_visit.sql
-- 官网访问计数：按业务日期聚合，一天一行（ADR-0034，02b-contract.md §2.10）
-- 写入使用 insert ... on conflict do update 的原子自增，不建逐条访问明细。

create table if not exists site_visit (
    visit_date date not null,
    visits     bigint not null default 0,
    updated_at timestamptz not null default now(),
    constraint pk_site_visit primary key (visit_date),
    constraint ck_site_visit_visits_non_negative check (visits >= 0)
);
