-- V18__learn_annotation_box_edited.sql
-- 任务 #149（ADR-0078）：记录标记框是否被手动调整过，用于批量「重新识别手动修改框」。
alter table learn_annotation
    add column if not exists box_edited boolean not null default false;
