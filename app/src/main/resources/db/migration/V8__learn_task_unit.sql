-- V8__learn_task_unit.sql
-- 任务单元绑定与标注题型（ADR-0050；任务 #52–#54）
--
-- unit_no：试卷上写的单元/UNIT 编号；NULL 表示用户选择「未知」。
-- 教材由 grade_id → learn_child_grade 推导（与 learn_textbook 唯一键一致），不重复存 textbook_id。
alter table learn_upload_task
    add column if not exists unit_no smallint;

alter table learn_upload_task
    drop constraint if exists ck_learn_upload_task_unit;
alter table learn_upload_task
    add constraint ck_learn_upload_task_unit
    check (unit_no is null or unit_no between 1 and 99);

-- question_type：题型维度（选择/填空/计算/解答/阅读/写作/听力/实验/其他/未分类）。
-- 旧标注默认「未分类」，不做追溯猜测。
alter table learn_annotation
    add column if not exists question_type varchar(32) not null default '未分类';

alter table learn_annotation
    drop constraint if exists ck_learn_annotation_question_type;
alter table learn_annotation
    add constraint ck_learn_annotation_question_type
    check (question_type in ('选择', '填空', '计算', '解答', '阅读', '写作', '听力', '实验', '其他', '未分类'));
