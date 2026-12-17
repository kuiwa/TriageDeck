package com.triagedeck.learn.api;

import java.util.List;
import java.util.UUID;

/**
 * 结构化试卷文档（ADR-0082 / 任务 159）：完整保留 OCR 内容并按阅读顺序编排。
 * 前端按页 → 大题 → 共享材料 → 小题渲染。
 */
public record ExamDocument(int version, List<ExamPage> pages, List<UUID> removedIds) {

    public static final int CURRENT_VERSION = 2;

    public ExamDocument(int version, List<ExamPage> pages) {
        this(version, pages, List.of());
    }

    public record ExamPage(
            UUID imageId,
            int ordinal,
            String fileName,
            List<ExamBlock> decorations,
            List<ExamBlock> intro,
            List<ExamSection> sections) {
    }

    public record ExamSection(
            String title,
            List<ExamBlock> shared,
            List<ExamQuestion> questions) {
    }

    public record ExamQuestion(
            UUID id,
            String number,
            List<ExamBlock> blocks) {

        public ExamQuestion(String number, List<ExamBlock> blocks) {
            this(null, number, blocks);
        }
    }

    /**
     * 版面块。kind：text / table / image / caption / option / answer / decoration；
     * type 为 OCR 原始类型（text/title/table/image/page_number...）；assetId 仅图片块有。
     */
    public record ExamBlock(
            UUID id,
            String kind,
            String type,
            String text,
            double x,
            double y,
            double w,
            double h,
            UUID assetId) {

        public ExamBlock(String kind, String type, String text, double x, double y, double w,
                         double h, UUID assetId) {
            this(null, kind, type, text, x, y, w, h, assetId);
        }
    }
}
