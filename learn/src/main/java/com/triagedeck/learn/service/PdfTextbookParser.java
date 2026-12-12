package com.triagedeck.learn.service;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.function.IntConsumer;
import java.util.regex.Pattern;

import org.apache.pdfbox.Loader;
import org.apache.pdfbox.cos.COSName;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDResources;
import org.apache.pdfbox.pdmodel.graphics.PDXObject;
import org.apache.pdfbox.pdmodel.graphics.image.PDImageXObject;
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
 *
 * <p>扫描件（ADR-0042）：这里不做 OCR，只按页给出「可提取字数 + 是否含位图 + 该页的块」，
 * 由 {@link LearnTextbookParseService} 决定哪些页要交给视觉模型识别。</p>
 */
public final class PdfTextbookParser {

    private static final Pattern UNIT = Pattern.compile("^第\\s*[一二三四五六七八九十百零〇\\d]+\\s*[单元讲课章节].{0,40}$");
    private static final Pattern SECTION = Pattern.compile("^\\d+(\\.\\d+)+\\s*[\\p{IsHan}A-Za-z].{0,40}$");
    private static final int MAX_HEADING_CHARS = 40;
    private static final double UNIT_RATIO = 1.12;
    private static final double PLAIN_RATIO = 1.30;
    private static final int MAX_PAGES = 1500;

    /**
     * 解析整本 PDF：返回逐页「可提取字数 / 是否含位图 / 字号启发式块」。
     *
     * <p>进度 0..100：第一遍（字数与字号直方图）占 0..40，第二遍（建块）占 40..100。</p>
     */
    public PdfDocumentScan scan(Path file, String fallbackTitle, int maxPages, IntConsumer onProgress)
            throws IOException {
        int pageLimit = maxPages > 0 ? maxPages : MAX_PAGES;
        IntConsumer progress = onProgress == null ? value -> { } : onProgress;
        String guessedTitle = fallbackTitle;
        try (PDDocument document = Loader.loadPDF(file.toFile())) {
            int pages = document.getNumberOfPages();
            if (pages > pageLimit) {
                throw new PdfPageLimitExceededException(pages, pageLimit);
            }
            if (document.getDocumentInformation() != null) {
                String pdfTitle = document.getDocumentInformation().getTitle();
                if (pdfTitle != null && !pdfTitle.isBlank()) {
                    guessedTitle = pdfTitle.strip();
                }
            }
            int[] chars = new int[pages + 1];
            double baseSize = medianBodySize(document, pages, chars,
                    page -> progress.accept(pages == 0 ? 40 : page * 40 / pages));
            Map<Integer, List<TextbookTreeBuilder.Block>> blocks = new HashMap<>();
            collectBlocks(document, pages, baseSize, blocks,
                    page -> progress.accept(pages == 0 ? 100 : 40 + page * 60 / pages));
            List<PdfPageScan> pageScans = new ArrayList<>(pages);
            for (int index = 1; index <= pages; index++) {
                pageScans.add(new PdfPageScan(index, chars[index],
                        hasImage(document.getPage(index - 1)),
                        blocks.getOrDefault(index, List.of())));
            }
            progress.accept(100);
            return new PdfDocumentScan(guessedTitle, pages, List.copyOf(pageScans));
        }
    }

    /** 第一遍：只统计正文字号直方图与每页可提取字数（不保留文本）。 */
    private static double medianBodySize(PDDocument document, int pages, int[] chars, IntConsumer onPage)
            throws IOException {
        Map<Float, Integer> histogram = new TreeMap<>();
        PDFTextStripper stripper = new PDFTextStripper() {
            @Override
            protected void startPage(PDPage page) throws IOException {
                super.startPage(page);
                onPage.accept(getCurrentPageNo());
            }

            @Override
            protected void writeString(String text, List<TextPosition> textPositions) throws IOException {
                super.writeString(text, textPositions);
                if (text == null) {
                    return;
                }
                int page = Math.max(1, Math.min(pages, getCurrentPageNo()));
                chars[page] += text.strip().length();
                if (text.strip().length() < 6) {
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

    /** 第二遍：按行建块（按页分组，供 OCR 页序合并），同时按页回报进度。 */
    private static void collectBlocks(PDDocument document, int pages, double baseSize,
                                      Map<Integer, List<TextbookTreeBuilder.Block>> blocks,
                                      IntConsumer onPage) throws IOException {
        Map<Integer, BlockBuilder> builders = new HashMap<>();
        PDFTextStripper stripper = new PDFTextStripper() {
            @Override
            protected void startPage(PDPage page) throws IOException {
                super.startPage(page);
                onPage.accept(getCurrentPageNo());
            }

            @Override
            protected void writeString(String text, List<TextPosition> textPositions) throws IOException {
                super.writeString(text, textPositions);
                float max = 0f;
                for (TextPosition position : textPositions) {
                    max = Math.max(max, position.getFontSizeInPt());
                }
                int page = Math.max(1, Math.min(pages, getCurrentPageNo()));
                builders.computeIfAbsent(page, key -> new BlockBuilder()).line(text, max, baseSize);
            }
        };
        stripper.setSortByPosition(true);
        stripper.getText(document);
        for (Map.Entry<Integer, BlockBuilder> entry : builders.entrySet()) {
            entry.getValue().flush();
            if (!entry.getValue().blocks.isEmpty()) {
                blocks.put(entry.getKey(), List.copyOf(entry.getValue().blocks));
            }
        }
    }

    /** 页面资源里是否有位图：没有文字 + 有图片才算扫描页，空白页不送 OCR。 */
    private static boolean hasImage(PDPage page) {
        PDResources resources = page.getResources();
        if (resources == null) {
            return false;
        }
        for (COSName name : resources.getXObjectNames()) {
            try {
                PDXObject xobject = resources.getXObject(name);
                if (xobject instanceof PDImageXObject) {
                    return true;
                }
            } catch (IOException e) {
                return false;
            }
        }
        return false;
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

        void line(String raw, float fontSize, double baseSize) {
            String text = raw == null ? "" : raw.strip();
            if (text.isEmpty()) {
                return;
            }
            int level = headingLevel(text, fontSize, baseSize);
            if (level > 0) {
                flush();
                blocks.add(new TextbookTreeBuilder.Block(level, text, ""));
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

    /** 单页扫描结果：可提取字数、是否含位图、字号启发式得到的块。 */
    public record PdfPageScan(int pageNumber, int charCount, boolean hasImage,
                              List<TextbookTreeBuilder.Block> blocks) {
    }

    /** 整本扫描结果，页序与文档一致。 */
    public record PdfDocumentScan(String title, int pageCount, List<PdfPageScan> pages) {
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
