-- V11__learn_image_diagnostics.sql
-- 任务 #76–#80（ADR-0054）：每张图的识别管线诊断快照。
-- 保存 OCR 原始文本、各阶段计数与坐标框 JSON，便于逐层定位「OCR 没识别 / 解析丢块 / 分组截断 / 落库覆盖」。
alter table learn_task_image
    add column if not exists ocr_raw_text text not null default '',
    add column if not exists ocr_marker_count int not null default 0,
    add column if not exists ocr_block_count int not null default 0,
    add column if not exists ocr_dropped_count int not null default 0,
    add column if not exists ocr_group_count int not null default 0,
    add column if not exists candidate_count int not null default 0,
    add column if not exists red_cluster_count int not null default 0,
    add column if not exists ocr_blocks_json text not null default '[]',
    add column if not exists red_clusters_json text not null default '[]',
    add column if not exists pipeline_note varchar(500) not null default '';
