-- 作业识别时实际使用的提示词快照（ADR-0119）：用于详情页调试查看
alter table learn_upload_task
    add column if not exists recognize_prompt_used varchar(1000) not null default '';
