-- V12__learn_task_controls.sql
-- 任务 #82–#91（ADR-0056）：
-- 1) 整任务识别次数（初始识别 + 最多一次重新识别）
alter table learn_upload_task
    add column if not exists analysis_count int not null default 0;

-- 2) 单页识别标记（已识别页不可再次点击，新增页可单独识别）
alter table learn_task_image
    add column if not exists analyzed_at timestamptz;

-- 3) 模型原始判定（用于 TP/FN/FP 统计；手工新增为 null）
alter table learn_annotation
    add column if not exists auto_status varchar(16);

update learn_annotation
set auto_status = case
        when source = 'MODEL' then status
        when status = 'CORRECT' then 'WRONG'
        else 'CORRECT'
    end
where auto_status is null;

alter table learn_annotation
    drop constraint if exists ck_learn_annotation_auto_status;
alter table learn_annotation
    add constraint ck_learn_annotation_auto_status
    check (auto_status is null or auto_status in ('WRONG', 'CORRECT'));
