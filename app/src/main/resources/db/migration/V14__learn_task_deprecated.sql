-- V14__learn_task_deprecated.sql
-- 任务 #104（ADR-0061）：历史作业废弃标记。
-- 被废弃的任务只置标记，不删除数据；列表置底灰显，不参与阶段汇总。
alter table learn_upload_task
    add column if not exists deprecated boolean not null default false;
