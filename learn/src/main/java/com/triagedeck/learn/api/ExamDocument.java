package com.triagedeck.learn.api;

import java.util.List;
import java.util.UUID;

/**
 * 结构化试卷文档（ADR-0082 / 任务 159、ADR-0088 / 任务 167）：完整保留 OCR 内容并按阅读顺序编排。
 * 前端按页 → 部分/大题 → 资料 → 小题渲染。
 */
public record ExamDocument(int version, List<ExamPage> pages, List<UUID> removedIds) {

    public static final int CURRENT_VERSION = 3;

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

    /**
     * 大题/部分。kind=part 表示「第一部分 听力」这类部分标题；kind=section 表示「五、完成短文」这类大题。
     * partTitle 记录所属部分；pageStart/pageEnd 记录跨页大题覆盖的页序号；shared 为大题资料（短文/对话/表格/答案行等）。
     */
    public record ExamSection(
            UUID id,
            String title,
            String kind,
            String partTitle,
            int pageStart,
            int pageEnd,
            List<ExamBlock> shared,
            List<ExamQuestion> questions) {

        /** 兼容旧文档与旧测试的 3 参构造。 */
        public ExamSection(String title, List<ExamBlock> shared, List<ExamQuestion> questions) {
            this(null, title, "section", "", 0, 0, shared, questions);
        }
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
     * 版面块。kind：text / table / image / caption / option / shared / decoration；
     * type 为 OCR 原始类型（text/title/table/image/page_number...）；assetId 仅图片块有；
     * originalText 为文字编辑前的原文（可还原，ADR-0089）；inline 表示图片与相邻并排图片同一行。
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
            UUID assetId,
            String originalText,
            boolean inline) {

        /** 兼容旧文档与旧测试的 8 参构造。 */
        public ExamBlock(String kind, String type, String text, double x, double y, double w,
                         double h, UUID assetId) {
            this(null, kind, type, text, x, y, w, h, assetId, null, false);
        }

        /** 兼容只带 id 的旧调用。 */
        public ExamBlock(UUID id, String kind, String type, String text, double x, double y,
                         double w, double h, UUID assetId) {
            this(id, kind, type, text, x, y, w, h, assetId, null, false);
        }

        public ExamBlock withText(String nextText, String nextOriginalText) {
            return new ExamBlock(id, kind, type, nextText, x, y, w, h, assetId,
                    nextOriginalText, inline);
        }

        public ExamBlock withInline(boolean nextInline) {
            return new ExamBlock(id, kind, type, text, x, y, w, h, assetId,
                    originalText, nextInline);
        }
    }
}
