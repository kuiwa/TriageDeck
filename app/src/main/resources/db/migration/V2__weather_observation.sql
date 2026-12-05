-- V2__weather_observation.sql
-- 天气观测快照与 collectionId 幂等（ADR-0016，02b-contract.md §2.8）
-- 供天气采集运行时持久化观测快照，并作为 collectionId 逻辑幂等台账；
-- 与 alerts_active/alerts_history 无外键关系，独立生命周期。

create table if not exists weather_observation (
    id              uuid primary key,
    collection_id   varchar(128) not null,
    source          varchar(128) not null,
    location_key    varchar(128) not null,
    observed_at     timestamptz not null,
    collected_at    timestamptz not null default now(),
    payload         jsonb not null default '{}',
    created_at      timestamptz not null default now()
);

create unique index if not exists uq_weather_observation_collection_id
    on weather_observation (collection_id);

create index if not exists idx_weather_observation_location
    on weather_observation (location_key, observed_at desc);
