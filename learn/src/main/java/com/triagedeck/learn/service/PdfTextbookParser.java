package com.triagedeck.learn.service;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.function.IntConsumer;
import java.util.regex.Pattern;

import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.text.PDFTextStripper;
import org.apache.pdfbox.text.TextPosition;

/**
 * PDF 教材解析：用字号做标题启发式（PDF 没有样式信息，只能猜）。
 *
 * <p>规则：以正文字号中位数为基准，明显更大且较短、且形如「第X单元 / 1.1」的行视为标题；
 * 其余并入正文。解析结果必须由管理员在界面校对后再导入——PDF 结构千差万别，
 * 自动识别只能给出草稿。</p>
 *
 * <p>大文件（ADR-0041）：用 {@link Loader#loadPDF(java.io.File)} 内存映射读取，
 * 并做<b>两遍扫描</b>——第一遍只统计字号直方图求中位数，第二遍才建块，
 * 避免把全量行对象留在堆里；两遍都按页回报进度。</p>
 */
public final class PdfTextbookParser {

    private static final Pattern UNIT = Pattern.compile("^第\\s*[一二三四五六七八九十百零〇\\d]+\\s*[单元讲课章节].{0,40}$");
    private static final Pattern SECTION = Pattern.compile("^\\d+(\\.\\d+)+\\s*[\\p{IsHan}A-Za-z].{0,40}$");
    private static final int MAX_HEADING_CHARS = 40;
    private static final double UNIT_RATIO = 1.12;
    private static final double PLAIN_RATIO = 1.30;
    private static final int MAX_PAGES = 1500;
    /** 多页却几乎没有文字 → 判定为扫描件（只有图片，没有文字层）。 */
    private static final int MIN_TEXT_CHARS = 50;

    public LearnParsedDocument parse(Path file, String fallbackTitle, int maxPages, IntConsumer onProgress)
            throws IOException {
        int pageLimit = maxPages > 0 ? maxPages : MAX_PAGES;
        IntConsumer progress = onProgress == null ? value -> { } : onProgress;
        List<TextbookTreeBuilder.Block> blocks;
        List<String> warnings = new ArrayList<>();
        String guessedTitle = fallbackTitle;
        int pages;
        int headings;
        int chars;
        try (PDDocument document = Loader.loadPDF(file.toFile())) {
            pages = document.getNumberOfPages();
            if (pages > pageLimit) {
                throw new PdfPageLimitExceededException(pages, pageLimit);
            }
            if (document.getDocumentInformation() != null) {
                String pdfTitle = document.getDocumentInformation().getTitle();
                if (pdfTitle != null && !pdfTitle.isBlank()) {
                    guessedTitle = pdfTitle.strip();
                }
            }
            double baseSize = medianBodySize(document, pages, page -> progress.accept(5 + page * 30 / 100));
            BlockBuilder builder = new BlockBuilder();
            collectBlocks(document, pages, baseSize, builder,
                    page -> progress.accept(35 + page * 50 / 100));
            blocks = builder.blocks;
            headings = builder.headings;
            chars = builder.chars;
        }
        if (pages > 1 && chars < MIN_TEXT_CHARS) {
            throw new ScannedPdfException(pages, chars);
        }
        if (headings == 0) {
            warnings.add("未检测到明显的标题字号或编号，已按「全文」单章导入；PDF 建议先转成带标题样式的 .docx 再解析");
        }
        return new LearnParsedDocument(guessedTitle, blocks, warnings);
    }

    /** 第一遍：只统计正文字号直方图（不保留文本），用于求中位数。 */
    private static double medianBodySize(PDDocument document, int pages, IntConsumer onPage) throws IOException {
        Map<Float, Integer> histogram = new TreeMap<>();
        PDFTextStripper stripper = new PDFTextStripper() {
            @Override
            protected void startPage(org.apache.pdfbox.pdmodel.PDPage page) throws IOException {
                super.startPage(page);
                int pageNumber = getCurrentPageNo();
                onPage.accept(pages == 0 ? 100 : Math.min(100, (pageNumber - 1) * 100 / pages));
            }

            @Override
            protected void writeString(String text, List<TextPosition> textPositions) throws IOException {
                super.writeString(text, textPositions);
                if (text == null || text.strip().length() < 6) {
                    return;
                }
                float max = 0f;
                for (TextPosition position : textPositions) {
                    max = Math.max(max, position.getFontSizeInPt());
                }
                if (max <= 0f) {
                    return;
                }
                histogram.merge(Math.round(max * 10f) / 10f, 1, Integer::sum);
            }
        };
        stripper.setSortByPosition(true);
        stripper.getText(document);
        int total = histogram.values().stream().mapToInt(Integer::intValue).sum();
        if (total == 0) {
            return 12.0;
        }
        int target = total / 2;
        int seen = 0;
        for (Map.Entry<Float, Integer> entry : histogram.entrySet()) {
            seen += entry.getValue();
            if (seen > target) {
                return entry.getKey();
            }
        }
        return histogram.keySet().stream().max(Comparator.naturalOrder()).orElse(12f);
    }

    /** 第二遍：按行建块，同时按页回报进度。 */
    private static void collectBlocks(PDDocument document, int pages, double baseSize,
                                      BlockBuilder builder, IntConsumer onPage) throws IOException {
        PDFTextStripper stripper = new PDFTextStripper() {
            @Override
            protected void startPage(org.apache.pdfbox.pdmodel.PDPage page) throws IOException {
                super.startPage(page);
                int pageNumber = getCurrentPageNo();
                onPage.accept(pages == 0 ? 100 : Math.min(100, (pageNumber - 1) * 100 / pages));
            }

            @Override
            protected void writeString(String text, List<TextPosition> textPositions) throws IOException {
                super.writeString(text, textPositions);
                float max = 0f;
                for (TextPosition position : textPositions) {
                    max = Math.max(max, position.getFontSizeInPt());
                }
                builder.line(text, max, baseSize);
            }
        };
        stripper.setSortByPosition(true);
        stripper.getText(document);
        builder.flush();
    }

    private static int headingLevel(String text, float fontSize, double baseSize) {
        if (text.length() > MAX_HEADING_CHARS) {
            return 0;
        }
        boolean bigger = fontSize >= baseSize * UNIT_RATIO;
        if (bigger && UNIT.matcher(text).matches()) {
            return 1;
        }
        if (bigger && SECTION.matcher(text).matches()) {
            return text.chars().filter(ch -> ch == '.').count() >= 2 ? 3 : 2;
        }
        if (fontSize >= baseSize * PLAIN_RATIO && text.length() <= 25) {
            return 1;
        }
        return 0;
    }

    private static final class BlockBuilder {

        private final List<TextbookTreeBuilder.Block> blocks = new ArrayList<>();
        private final StringBuilder body = new StringBuilder();
        private int headings;
        private int chars;

        void line(String raw, float fontSize, double baseSize) {
            String text = raw == null ? "" : raw.strip();
            if (text.isEmpty()) {
                return;
            }
            chars += text.length();
            int level = headingLevel(text, fontSize, baseSize);
            if (level > 0) {
                flush();
                blocks.add(new TextbookTreeBuilder.Block(level, text, ""));
                headings++;
            } else {
                if (!body.isEmpty()) {
                    body.append('\n');
                }
                body.append(text);
            }
        }

        void flush() {
            String text = body.toString().strip();
            if (!text.isEmpty()) {
                blocks.add(new TextbookTreeBuilder.Block(0, null, text));
            }
            body.setLength(0);
        }
    }

    /** 页数超限：由调用方转成 400，避免解析超大文件占用内存与 CPU。 */
    public static final class PdfPageLimitExceededException extends IOException {

        private final int pages;
        private final int limit;

        PdfPageLimitExceededException(int pages, int limit) {
            super("pdf has " + pages + " pages, limit " + limit);
            this.pages = pages;
            this.limit = limit;
        }

        public int pages() {
            return pages;
        }

        public int limit() {
            return limit;
        }
    }

    /** 扫描件（只有图片、没有文字层）：给出可操作提示，不静默产出空教材。 */
    public static final class ScannedPdfException extends IOException {

        private final int pages;
        private final int chars;

        ScannedPdfException(int pages, int chars) {
            super("pdf has " + pages + " pages but only " + chars + " extractable characters");
            this.pages = pages;
            this.chars = chars;
        }

        public int pages() {
            return pages;
        }

        public int chars() {
            return chars;
        }
    }
}
