-- V10__learn_annotation_status_exam_date.sql
-- 任务 #68–#73（ADR-0052）：
-- 1) 标注增加 status：WRONG（错题）/ CORRECT（正确题块，默认不显示）/ UNSURE（待确认）；旧数据默认 WRONG。
-- 2) 任务增加 exam_date：做题日期，默认当天。
alter table learn_annotation
    add column if not exists status varchar(16) not null default 'WRONG';

alter table learn_annotation
    drop constraint if exists ck_learn_annotation_status;
alter table learn_annotation
    add constraint ck_learn_annotation_status
    check (status in ('WRONG', 'CORRECT', 'UNSURE'));

alter table learn_upload_task
    add column if not exists exam_date date not null default current_date;
