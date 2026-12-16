-- V16__learn_grade_effective_per_subject.sql
-- 任务 #111（ADR-0067）：每个孩子每个学科各有一个生效年级（年级字符串带「上/下」，不新增列）。
-- 原部分唯一索引只允许每个孩子一个生效行，改为 (child_id, subject)。
drop index if exists uq_learn_child_grade_effective;
create unique index if not exists uq_learn_child_grade_effective_subject
    on learn_child_grade (child_id, subject) where effective;
