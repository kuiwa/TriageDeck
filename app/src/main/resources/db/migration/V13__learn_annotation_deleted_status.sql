-- V13__learn_annotation_deleted_status.sql
-- 任务 #92（ADR-0057）：AI 标注被用户手动删除时不物理删除，改为 status='DELETED'（灰色显示，计入 FP）。
alter table learn_annotation
    drop constraint if exists ck_learn_annotation_status;
alter table learn_annotation
    add constraint ck_learn_annotation_status
    check (status in ('WRONG', 'CORRECT', 'UNSURE', 'DELETED'));
