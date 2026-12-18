package com.triagedeck.learn.api;

import java.util.List;
import java.util.UUID;

/**
 * 结构化试卷文档（ADR-0082 / 任务 159、ADR-0088 / 任务 167）：完整保留 OCR 内容并按阅读顺序编排。
 * 前端按页 → 部分/大题 → 资料 → 小题渲染。
 */
public record ExamDocument(int version, List<ExamPage> pages, List<UUID> removedIds,
                           List<QuestionStatusOverride> statusOverrides,
                           List<UUID> handwritingRestoredIds) {

    public static final int CURRENT_VERSION = 4;

    public ExamDocument(int version, List<ExamPage> pages) {
        this(version, pages, List.of(), List.of(), List.of());
    }

    /** 兼容任务 159-170 的三参构造。 */
    public ExamDocument(int version, List<ExamPage> pages, List<UUID> removedIds) {
        this(version, pages, removedIds, List.of(), List.of());
    }

    /** 兼容阶段 3 的四参构造。 */
    public ExamDocument(int version, List<ExamPage> pages, List<UUID> removedIds,
                        List<QuestionStatusOverride> statusOverrides) {
        this(version, pages, removedIds, statusOverrides, List.of());
    }

    /** 人工改判的题目状态覆盖层（ADR-0091）：只保存覆盖值，不改写 OCR 原文。 */
    public record QuestionStatusOverride(UUID questionId, String status, String updatedAt) {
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

    /**
     * 小题。pageOrdinal 记录所属页（跨页合并后仍可定位标注）；
     * status/statusSource 为读取时派生的错题判定（WRONG/CORRECT/UNSURE 或 null；
     * 来源 OVERRIDE 人工改判 / MODEL AI 判定 / MANUAL 手工标注），不写入 OCR 原文。
     */
    public record ExamQuestion(
            UUID id,
            String number,
            List<ExamBlock> blocks,
            int pageOrdinal,
            String status,
            String statusSource) {

        public ExamQuestion(UUID id, String number, List<ExamBlock> blocks) {
            this(id, number, blocks, 0, null, null);
        }

        public ExamQuestion(String number, List<ExamBlock> blocks) {
            this(null, number, blocks, 0, null, null);
        }

        public ExamQuestion withStatus(String nextStatus, String nextSource) {
            return new ExamQuestion(id, number, blocks, pageOrdinal, nextStatus, nextSource);
        }

        public ExamQuestion withPageOrdinal(int ordinal) {
            return new ExamQuestion(id, number, blocks, ordinal, status, statusSource);
        }
    }

    /**
     * 版面块。kind：text / table / image / caption / option / shared / decoration；
     * type 为 OCR 原始类型（text/title/table/image/page_number...）；assetId 仅图片块有；
     * originalText 为文字编辑前的原文（可还原，ADR-0089）；inline 表示图片与相邻并排图片同一行；
     * cleanText 为读取时派生的去手写文本（ADR-0095，与 text 不同时才非空，不落库）。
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
            boolean inline,
            String cleanText) {

        /** 兼容旧文档与旧测试的 8 参构造。 */
        public ExamBlock(String kind, String type, String text, double x, double y, double w,
                         double h, UUID assetId) {
            this(null, kind, type, text, x, y, w, h, assetId, null, false, null);
        }

        /** 兼容只带 id 的旧调用。 */
        public ExamBlock(UUID id, String kind, String type, String text, double x, double y,
                         double w, double h, UUID assetId) {
            this(id, kind, type, text, x, y, w, h, assetId, null, false, null);
        }

        /** 兼容 ADR-0089 的 11 参构造（不含 cleanText）。 */
        public ExamBlock(UUID id, String kind, String type, String text, double x, double y,
                         double w, double h, UUID assetId, String originalText, boolean inline) {
            this(id, kind, type, text, x, y, w, h, assetId, originalText, inline, null);
        }

        public ExamBlock withText(String nextText, String nextOriginalText) {
            return new ExamBlock(id, kind, type, nextText, x, y, w, h, assetId,
                    nextOriginalText, inline, null);
        }

        public ExamBlock withInline(boolean nextInline) {
            return new ExamBlock(id, kind, type, text, x, y, w, h, assetId,
                    originalText, nextInline, cleanText);
        }

        public ExamBlock withCleanText(String nextCleanText) {
            return new ExamBlock(id, kind, type, text, x, y, w, h, assetId,
                    originalText, inline, nextCleanText);
        }
    }
}
