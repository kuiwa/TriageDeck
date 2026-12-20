-- V21__learn_chunk_chapter_index.sql
-- 章节正文拼接按 chapter_id + ordinal 查询（ADR-0104：学习中心接口延迟优化）
create index if not exists idx_learn_chunk_chapter
    on learn_textbook_chunk (chapter_id, ordinal);
