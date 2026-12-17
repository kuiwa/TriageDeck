-- V19__learn_exam_document.sql
-- 学习中心：结构化试卷文档与 OCR 图片裁剪资产（ADR-0082 / 任务 159）
create table if not exists learn_exam_document (
    id            uuid not null,
    task_id       uuid not null references learn_upload_task (id) on delete cascade,
    image_id      uuid not null references learn_task_image (id) on delete cascade,
    document_json text not null,
    created_at    timestamptz not null default now(),
    updated_at    timestamptz not null default now(),
    constraint pk_learn_exam_document primary key (id),
    constraint uq_learn_exam_document_task_image unique (task_id, image_id),
    constraint ck_learn_exam_document_json check (char_length(document_json) > 0)
);

create index if not exists idx_learn_exam_document_task
    on learn_exam_document (task_id);

create table if not exists learn_exam_asset (
    id           uuid not null,
    task_id      uuid not null references learn_upload_task (id) on delete cascade,
    image_id     uuid not null references learn_task_image (id) on delete cascade,
    storage_path varchar(500) not null,
    x            double precision not null,
    y            double precision not null,
    w            double precision not null,
    h            double precision not null,
    caption      varchar(500) not null default '',
    created_at   timestamptz not null default now(),
    constraint pk_learn_exam_asset primary key (id),
    constraint ck_learn_exam_asset_box check (x >= 0 and y >= 0 and w > 0 and h > 0)
);

create index if not exists idx_learn_exam_asset_task_image
    on learn_exam_asset (task_id, image_id);
