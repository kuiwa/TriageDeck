-- V4__guestbook_message.sql
-- 登录用户（含 guest）留言，管理员查看（ADR-0035，02b-contract.md §2.11）
-- 只增不改；作者来自 JWT，不建本地用户外键。

create table if not exists guestbook_message (
    id             uuid not null,
    author         varchar(128) not null,
    author_subject varchar(128) not null,
    content        varchar(1000) not null,
    created_at     timestamptz not null default now(),
    constraint pk_guestbook_message primary key (id),
    constraint ck_guestbook_message_content_len
        check (char_length(content) between 1 and 1000)
);

create index if not exists idx_guestbook_message_created
    on guestbook_message (created_at desc, id);
