-- 作业专用提示词已取消（ADR-0121）：清空历史任务上的专用提示词与其识别快照，统一使用设置页生效预设
update learn_upload_task
set recognize_prompt_used = ''
where recognize_prompt_extra <> '';

update learn_upload_task
set recognize_prompt_extra = ''
where recognize_prompt_extra <> '';
