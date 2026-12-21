-- 作业备注（ADR-0113）：详情页更多操作里记录的文字信息，可为空
alter table learn_upload_task
    add column if not exists note varchar(2000) not null default '';
