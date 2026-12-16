-- V15__learn_annotation_question_text.sql
-- 任务 #106（ADR-0062）：错题完整题目原文（OCR 题块，含选项），用于错题集展示与打印。
-- stem 继续保留（≤500 字，参与教材匹配）；question_text 不截断到 500，旧数据为空时由服务端按 OCR 诊断回推。
alter table learn_annotation
    add column if not exists question_text text not null default '';
