-- 作业专用识别提示词（ADR-0117）：覆盖设置里的全局提示词；识别后不可修改
alter table learn_upload_task
    add column if not exists recognize_prompt_extra varchar(1000) not null default '';
