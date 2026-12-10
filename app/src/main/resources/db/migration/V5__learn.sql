-- V5__learn.sql
-- 学习中心（learn.kevivian.com）：档案、孩子、教材知识库、上传任务、标注、总结（ADR-0037）
--
-- 教材检索使用 PostgreSQL 自带的 pg_trgm（官方 postgres:16 镜像已包含），
-- 不引入 pgvector，也不需要额外镜像（ADR-0037 §2）。
create extension if not exists pg_trgm;

-- 用户自述档案（关键身份仍在 Keycloak，仅 sub 与角色来自 JWT）
create table if not exists learn_profile (
    subject      varchar(128) not null,
    display_name varchar(128) not null,
    role         varchar(16) not null,
    created_at   timestamptz not null default now(),
    updated_at   timestamptz not null default now(),
    constraint pk_learn_profile primary key (subject),
    constraint ck_learn_profile_role check (role in ('PARENT', 'TEACHER', 'STUDENT'))
);

create table if not exists learn_child (
    id            uuid not null,
    owner_subject varchar(128) not null,
    name          varchar(64) not null,
    created_at    timestamptz not null default now(),
    constraint pk_learn_child primary key (id),
    constraint ck_learn_child_name check (char_length(name) between 1 and 64)
);

create index if not exists idx_learn_child_owner
    on learn_child (owner_subject, created_at);

-- 一个孩子可以挂多个年级/教材，但同一时刻只有一个 effective（部分唯一索引保证）
create table if not exists learn_child_grade (
    id         uuid not null,
    child_id   uuid not null references learn_child (id) on delete cascade,
    grade      varchar(16) not null,
    subject    varchar(32) not null,
    publisher  varchar(64) not null default '',
    edition    varchar(32) not null default '',
    effective  boolean not null default false,
    created_at timestamptz not null default now(),
    constraint pk_learn_child_grade primary key (id),
    constraint ck_learn_child_grade_grade check (char_length(grade) between 1 and 16),
    constraint ck_learn_child_grade_subject check (char_length(subject) between 1 and 32)
);

create unique index if not exists uq_learn_child_grade_effective
    on learn_child_grade (child_id) where effective;
create unique index if not exists uq_learn_child_grade_key
    on learn_child_grade (child_id, grade, subject, publisher, edition);

-- 教材元数据：仓库只内置自编示例（source=BUILTIN），真实教材由管理员导入（source=UPLOADED）
create table if not exists learn_textbook (
    id         uuid not null,
    subject    varchar(32) not null,
    grade      varchar(16) not null,
    publisher  varchar(64) not null default '',
    edition    varchar(32) not null default '',
    title      varchar(200) not null,
    source     varchar(16) not null,
    created_by varchar(128) not null default '',
    created_at timestamptz not null default now(),
    constraint pk_learn_textbook primary key (id),
    constraint ck_learn_textbook_source check (source in ('BUILTIN', 'UPLOADED'))
);

create unique index if not exists uq_learn_textbook_key
    on learn_textbook (subject, grade, publisher, edition);

create table if not exists learn_textbook_chapter (
    id          uuid not null,
    textbook_id uuid not null references learn_textbook (id) on delete cascade,
    parent_id   uuid references learn_textbook_chapter (id) on delete cascade,
    ordinal     int not null default 0,
    title       varchar(200) not null,
    path        varchar(500) not null,
    created_at  timestamptz not null default now(),
    constraint pk_learn_textbook_chapter primary key (id)
);

create index if not exists idx_learn_chapter_textbook
    on learn_textbook_chapter (textbook_id, ordinal);

create table if not exists learn_knowledge_point (
    id          uuid not null,
    chapter_id  uuid not null references learn_textbook_chapter (id) on delete cascade,
    code        varchar(64) not null,
    name        varchar(200) not null,
    description varchar(1000) not null default '',
    constraint pk_learn_knowledge_point primary key (id)
);

create unique index if not exists uq_learn_knowledge_point_code
    on learn_knowledge_point (chapter_id, code);

-- RAG 切片：pg_trgm 相似度召回（中文按 3 字元切分，配合关键词加权）
create table if not exists learn_textbook_chunk (
    id                 uuid not null,
    textbook_id        uuid not null references learn_textbook (id) on delete cascade,
    chapter_id         uuid not null references learn_textbook_chapter (id) on delete cascade,
    knowledge_point_id uuid references learn_knowledge_point (id) on delete set null,
    ordinal            int not null default 0,
    content            text not null,
    char_count         int not null,
    constraint pk_learn_textbook_chunk primary key (id),
    constraint ck_learn_textbook_chunk_len check (char_count between 1 and 2000)
);

create index if not exists idx_learn_chunk_textbook
    on learn_textbook_chunk (textbook_id);
create index if not exists idx_learn_chunk_trgm
    on learn_textbook_chunk using gin (content gin_trgm_ops);

-- 上传/分析任务
create table if not exists learn_upload_task (
    id            uuid not null,
    owner_subject varchar(128) not null,
    child_id      uuid not null references learn_child (id) on delete cascade,
    grade_id      uuid references learn_child_grade (id) on delete set null,
    title         varchar(200) not null default '',
    status        varchar(16) not null,
    progress      int not null default 0,
    image_count   int not null default 0,
    error_message varchar(500) not null default '',
    created_at    timestamptz not null default now(),
    updated_at    timestamptz not null default now(),
    constraint pk_learn_upload_task primary key (id),
    constraint ck_learn_upload_task_status
        check (status in ('PENDING', 'ANALYZING', 'ANALYZED', 'SUMMARIZED', 'FAILED')),
    constraint ck_learn_upload_task_progress check (progress between 0 and 100)
);

create index if not exists idx_learn_upload_task_owner
    on learn_upload_task (owner_subject, created_at desc);

create table if not exists learn_task_image (
    id           uuid not null,
    task_id      uuid not null references learn_upload_task (id) on delete cascade,
    ordinal      int not null,
    file_name    varchar(200) not null,
    content_type varchar(64) not null,
    byte_size    bigint not null,
    storage_path varchar(500) not null,
    created_at   timestamptz not null default now(),
    constraint pk_learn_task_image primary key (id),
    constraint ck_learn_task_image_size check (byte_size > 0),
    constraint ck_learn_task_image_type
        check (content_type in ('image/jpeg', 'image/png', 'image/webp'))
);

create unique index if not exists uq_learn_task_image_ordinal
    on learn_task_image (task_id, ordinal);

-- 图上标注：归一化坐标 0..1（与图片像素尺寸无关，前端缩放不丢框）
create table if not exists learn_annotation (
    id                 uuid not null,
    task_id            uuid not null references learn_upload_task (id) on delete cascade,
    image_id           uuid not null references learn_task_image (id) on delete cascade,
    x                  numeric(6, 5) not null,
    y                  numeric(6, 5) not null,
    w                  numeric(6, 5) not null,
    h                  numeric(6, 5) not null,
    label              varchar(200) not null,
    error_type         varchar(32) not null default '',
    chapter_id         uuid references learn_textbook_chapter (id) on delete set null,
    knowledge_point_id uuid references learn_knowledge_point (id) on delete set null,
    confidence         numeric(4, 3) not null default 0,
    source             varchar(8) not null,
    created_at         timestamptz not null default now(),
    updated_at         timestamptz not null default now(),
    constraint pk_learn_annotation primary key (id),
    constraint ck_learn_annotation_source check (source in ('MODEL', 'MANUAL')),
    constraint ck_learn_annotation_label check (char_length(label) between 1 and 200),
    constraint ck_learn_annotation_box
        check (x >= 0 and y >= 0 and w > 0 and h > 0 and x + w <= 1.00001 and y + h <= 1.00001),
    constraint ck_learn_annotation_confidence check (confidence >= 0 and confidence <= 1)
);

create index if not exists idx_learn_annotation_task
    on learn_annotation (task_id);
create index if not exists idx_learn_annotation_image
    on learn_annotation (image_id);

-- 单任务总结（markdown 文本；degraded=true 表示模板降级而非模型生成）
create table if not exists learn_summary (
    task_id    uuid not null references learn_upload_task (id) on delete cascade,
    content    text not null,
    degraded   boolean not null default false,
    model      varchar(64) not null default '',
    created_at timestamptz not null default now(),
    updated_at timestamptz not null default now(),
    constraint pk_learn_summary primary key (task_id)
);

-- 阶段汇总：一个时间窗口内被选中的任务
create table if not exists learn_stage_report (
    id            uuid not null,
    owner_subject varchar(128) not null,
    child_id      uuid not null references learn_child (id) on delete cascade,
    from_date     date not null,
    to_date       date not null,
    task_count    int not null default 0,
    content       text not null,
    degraded      boolean not null default false,
    created_at    timestamptz not null default now(),
    constraint pk_learn_stage_report primary key (id),
    constraint ck_learn_stage_report_range check (from_date <= to_date)
);

create index if not exists idx_learn_stage_report_owner
    on learn_stage_report (owner_subject, child_id, created_at desc);

create table if not exists learn_stage_report_task (
    report_id uuid not null references learn_stage_report (id) on delete cascade,
    task_id   uuid not null references learn_upload_task (id) on delete cascade,
    constraint pk_learn_stage_report_task primary key (report_id, task_id)
);
