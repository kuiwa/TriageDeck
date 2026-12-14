-- V9__learn_task_unit_label.sql
-- 任务单元标签（ADR-0051；任务 #66）：支持「期中 / 期末 / 自定义」等非编号项。
-- unit_no 仍表示带编号单元；unit_label 表示期中/期末/自定义文本；两者均为空表示「未知」。
alter table learn_upload_task
    add column if not exists unit_label varchar(64) not null default '';

alter table learn_upload_task
    drop constraint if exists ck_learn_upload_task_unit_label;
alter table learn_upload_task
    add constraint ck_learn_upload_task_unit_label
    check (char_length(unit_label) <= 32);
