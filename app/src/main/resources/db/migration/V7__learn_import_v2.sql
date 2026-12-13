-- V7__learn_import_v2.sql
-- 教材导入 v2（ADR-0045）：章节页码、题干、任务参考文件
--
-- 页码只来自 MinerU JSON 的 page_idx；docx/pdf 没有可靠页码时保持 NULL，
-- 读取方据此决定是否展示「第 X–Y 页」。两个列都可空，约束只保证区间不倒置。
alter table learn_textbook_chapter
    add column if not exists page_from int,
    add column if not exists page_to   int;

alter table learn_textbook_chapter
    drop constraint if exists ck_learn_chapter_pages;
alter table learn_textbook_chapter
    add constraint ck_learn_chapter_pages
    check (page_from is null or page_to is null or page_from <= page_to);

-- 题干：视觉模型从错题截图里抽出的题目文字，用于把「第3题计算错误」这类短标签
-- 变成可检索的 query（ADR-0045 §7）。空串表示模型未提供。
alter table learn_annotation
    add column if not exists stem varchar(500) not null default '';

-- 参考文件：管理员可同时上传 MinerU 导出的 .md 做校对，只用于预览与标题序列比对，
-- 从不参与建库。原文件解析结束即删，参考文件保留到任务被删除。
alter table learn_textbook_job
    add column if not exists reference_name varchar(200) not null default '',
    add column if not exists reference_path varchar(500) not null default '';
