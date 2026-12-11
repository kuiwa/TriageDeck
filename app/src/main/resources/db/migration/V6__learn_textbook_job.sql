-- V6__learn_textbook_job.sql
-- 教材文档（.docx/.pdf）上传解析任务（ADR-0041）
--
-- 解析是耗时操作（大文件可达数分钟）且可能失败，因此改为「上传落盘 → 后台解析 → 前端轮询」：
-- 接口只负责建任务，进度与错误都写在这一行里。
-- 原文件在解析结束（成功或失败）后立即删除，这里只保留存储路径用于崩溃恢复时的清理。
create table if not exists learn_textbook_job (
    id            uuid not null,
    owner_subject varchar(128) not null,
    file_name     varchar(200) not null,
    content_type  varchar(128) not null default '',
    byte_size     bigint not null,
    storage_path  varchar(500) not null default '',
    status        varchar(16) not null,
    progress      int not null default 0,
    message       varchar(500) not null default '',
    draft_json    text,
    warnings_json text not null default '[]',
    created_at    timestamptz not null default now(),
    updated_at    timestamptz not null default now(),
    constraint pk_learn_textbook_job primary key (id),
    constraint ck_learn_textbook_job_status
        check (status in ('PENDING', 'PARSING', 'READY', 'FAILED')),
    constraint ck_learn_textbook_job_progress check (progress between 0 and 100),
    constraint ck_learn_textbook_job_size check (byte_size > 0)
);

create index if not exists idx_learn_textbook_job_owner
    on learn_textbook_job (owner_subject, created_at desc);
