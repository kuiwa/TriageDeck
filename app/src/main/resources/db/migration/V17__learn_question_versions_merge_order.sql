-- V17__learn_question_versions_merge_order.sql
-- 任务 #128 #134 #142（ADR-0073 / ADR-0074）：
-- 1) 删除标注语义改为标记为正确（历史 DELETED 回填为 CORRECT，auto_status 保留用于统计 FP）。
-- 2) 题目支持原始/修改两个版本、多题合并与拖拽排序。
alter table learn_annotation
    add column if not exists edited_question_text text not null default '';
alter table learn_annotation
    add column if not exists active_version varchar(16) not null default 'ORIGINAL';
alter table learn_annotation
    drop constraint if exists ck_learn_annotation_active_version;
alter table learn_annotation
    add constraint ck_learn_annotation_active_version
    check (active_version in ('ORIGINAL', 'EDITED'));
alter table learn_annotation
    add column if not exists merged_into uuid references learn_annotation (id) on delete set null;
alter table learn_annotation
    add column if not exists sort_order int;

update learn_annotation
set status = 'CORRECT'
where status = 'DELETED';
