package com.triagedeck.learn.service;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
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
 */
public final class PdfTextbookParser {

    private static final Pattern UNIT = Pattern.compile("^第\\s*[一二三四五六七八九十百零〇\\d]+\\s*[单元讲课章节].{0,40}$");
    private static final Pattern SECTION = Pattern.compile("^\\d+(\\.\\d+)+\\s*[\\p{IsHan}A-Za-z].{0,40}$");
    private static final int MAX_HEADING_CHARS = 40;
    private static final double UNIT_RATIO = 1.12;
    private static final double PLAIN_RATIO = 1.30;
    private static final int MAX_PAGES = 1500;

    public LearnParsedDocument parse(byte[] bytes, String fallbackTitle, int maxPages) throws IOException {
        int pageLimit = maxPages > 0 ? maxPages : MAX_PAGES;
        List<Line> lines = new ArrayList<>();
        String guessedTitle = fallbackTitle;
        try (PDDocument document = Loader.loadPDF(bytes)) {
            if (document.getNumberOfPages() > pageLimit) {
                throw new PdfPageLimitExceededException(document.getNumberOfPages(), pageLimit);
            }
            LineCollector collector = new LineCollector(lines);
            collector.setSortByPosition(true);
            collector.getText(document);
            if (document.getDocumentInformation() != null) {
                String pdfTitle = document.getDocumentInformation().getTitle();
                if (pdfTitle != null && !pdfTitle.isBlank()) {
                    guessedTitle = pdfTitle.strip();
                }
            }
        }

        double baseSize = medianBodySize(lines);
        List<TextbookTreeBuilder.Block> blocks = new ArrayList<>();
        StringBuilder body = new StringBuilder();
        int headingCount = 0;
        for (Line line : lines) {
            String text = line.text().strip();
            if (text.isEmpty()) {
                continue;
            }
            int level = headingLevel(text, line.fontSize(), baseSize);
            if (level > 0) {
                flush(blocks, body);
                blocks.add(new TextbookTreeBuilder.Block(level, text, ""));
                headingCount++;
            } else {
                if (!body.isEmpty()) {
                    body.append('\n');
                }
                body.append(text);
            }
        }
        flush(blocks, body);
        List<String> warnings = new ArrayList<>();
        if (headingCount == 0) {
            warnings.add("未检测到明显的标题字号或编号，已按「全文」单章导入；PDF 建议先转成带标题样式的 .docx 再解析");
        }
        return new LearnParsedDocument(guessedTitle, blocks, warnings);
    }

    private static void flush(List<TextbookTreeBuilder.Block> blocks, StringBuilder body) {
        String text = body.toString().strip();
        if (!text.isEmpty()) {
            blocks.add(new TextbookTreeBuilder.Block(0, null, text));
        }
        body.setLength(0);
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

    /** 正文字号中位数：只统计较长的行，避免把标题自身算进基准。 */
    private static double medianBodySize(List<Line> lines) {
        List<Float> sizes = lines.stream()
                .filter(line -> line.text().strip().length() >= 6)
                .map(Line::fontSize)
                .filter(size -> size > 0)
                .sorted(Comparator.naturalOrder())
                .toList();
        if (sizes.isEmpty()) {
            return 12.0;
        }
        return sizes.get(sizes.size() / 2);
    }

    private record Line(String text, float fontSize) {
    }

    private static final class LineCollector extends PDFTextStripper {

        private final List<Line> target;

        LineCollector(List<Line> target) {
            this.target = target;
        }

        @Override
        protected void writeString(String text, List<TextPosition> textPositions) throws IOException {
            super.writeString(text, textPositions);
            float max = 0f;
            for (TextPosition position : textPositions) {
                max = Math.max(max, position.getFontSizeInPt());
            }
            target.add(new Line(text == null ? "" : text, max));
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
}
