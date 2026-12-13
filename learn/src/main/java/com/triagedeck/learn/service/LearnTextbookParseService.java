package com.triagedeck.learn.service;

import java.io.BufferedInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.StringJoiner;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorCompletionService;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.IntConsumer;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.triagedeck.learn.api.LearnTextbookDraft;
import com.triagedeck.learn.api.LearnTextbookImportRequest;
import com.triagedeck.learn.config.LearnProperties;

import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

/**
 * 教材文档解析入口：按扩展名/媒体类型分派到 docx 或 pdf，产出可编辑的草稿。
 *
 * <p>由后台任务调用（ADR-0041）：入参是磁盘路径而不是字节数组，解析进度经回调上报。
 * <b>永不自动入库</b>：解析质量取决于原文件结构，草稿必须由管理员校对后再调导入接口。
 * 老式 .doc 需要额外依赖（poi-scratchpad），这里直接提示另存为 .docx。</p>
 *
 * <p>扫描版 PDF（ADR-0042）：按页判断，只有「没有文字层 + 含位图」的页才交给视觉模型 OCR，
 * 其余页仍用字号启发式解析，最后按页序合并。</p>
 *
 * <p>所有格式解析完统一过 {@link TextbookStructureNormalizer}（语义分层）与
 * {@link KnowledgePointGenerator}（生成知识点），见 ADR-0045。</p>
 */
@Service
public class LearnTextbookParseService {

    private static final Logger log = LoggerFactory.getLogger(LearnTextbookParseService.class);

    /** 低于该字数且页面含图片时，判定该页为扫描页。 */
    private static final int MIN_PAGE_TEXT_CHARS = 20;
    /** 文字层扫描占 0..50，OCR 占 50..100。 */
    private static final int TEXT_PASS_PERCENT = 50;

    private final LearnProperties properties;
    private final VisionOcrClient ocrClient;
    private final DocxTextbookParser docxParser = new DocxTextbookParser();
    private final PdfTextbookParser pdfParser = new PdfTextbookParser();
    private final ContentListTextbookParser contentListParser;

    public LearnTextbookParseService(LearnProperties properties, VisionOcrClient ocrClient,
                                     ObjectMapper objectMapper) {
        this.properties = properties;
        this.ocrClient = ocrClient;
        this.contentListParser = new ContentListTextbookParser(objectMapper);
    }

    /** 解析文档为标题块 + 提示；进度 0..100，失败时抛出可读异常由调用方转成任务失败原因。 */
    public LearnParsedDocument parse(Path file, String fileName, String contentType, IntConsumer progress)
            throws IOException {
        IntConsumer reporter = progress == null ? value -> { } : progress;
        String name = fileName == null ? "" : fileName.strip();
        String lower = name.toLowerCase(Locale.ROOT);
        String baseTitle = stripExtension(name);
        LearnParsedDocument raw;
        if (lower.endsWith(".docx") || isContentType(contentType, "wordprocessingml.document")) {
            try (InputStream in = new BufferedInputStream(Files.newInputStream(file))) {
                raw = docxParser.parse(in, baseTitle, properties.getMaxParseTextChars(), reporter);
            }
        } else if (lower.endsWith(".pdf") || isContentType(contentType, "pdf")) {
            raw = parsePdf(file, baseTitle, reporter);
        } else if (lower.endsWith(".json") || isContentType(contentType, "json")) {
            try (InputStream in = new BufferedInputStream(Files.newInputStream(file))) {
                raw = contentListParser.parse(in, baseTitle);
            }
            reporter.accept(100);
        } else if (lower.endsWith(".doc")) {
            throw new UnsupportedDocumentException("老式 .doc 暂不支持，请在 Word 里另存为 .docx 后重新上传");
        } else if (lower.endsWith(".md")) {
            throw new UnsupportedDocumentException(
                    "Markdown 请作为「校对参考」上传；主文件请用 MinerU 导出的 JSON 或 .docx / .pdf");
        } else {
            throw new UnsupportedDocumentException(
                    "只支持 .json / .docx / .pdf（Markdown 走「校对参考」）；其它格式请改用 JSON 导入");
        }
        List<String> rawTitles = raw.blocks().stream()
                .filter(block -> block.level() > 0 && block.title() != null)
                .map(TextbookTreeBuilder.Block::title)
                .toList();
        return normalize(raw, rawTitles);
    }

    /**
     * 统一语义分层：中文走单元 / 课文 / 栏目，英语走 UNIT / 附录（ADR-0045 §2、ADR-0046）。
     * {@code rawTitles} 保留归一化前的标题序列，供校对参考比对。
     */
    private static LearnParsedDocument normalize(LearnParsedDocument raw, List<String> rawTitles) {
        TextbookStructureNormalizer.Result result = TextbookStructureNormalizer.normalize(raw.blocks());
        List<String> warnings = new ArrayList<>(raw.warnings());
        warnings.addAll(result.report().warnings());
        return new LearnParsedDocument(raw.title(), result.blocks(), warnings, result.report(), rawTitles);
    }

    private LearnParsedDocument parsePdf(Path file, String title, IntConsumer progress) throws IOException {
        PdfTextbookParser.PdfDocumentScan scan = pdfParser.scan(file, title,
                properties.getMaxParsePages(), value -> progress.accept(value * TEXT_PASS_PERCENT / 100));
        List<Integer> scannedPages = scan.pages().stream()
                .filter(page -> page.charCount() < MIN_PAGE_TEXT_CHARS && page.hasImage())
                .map(PdfTextbookParser.PdfPageScan::pageNumber)
                .toList();
        if (scannedPages.isEmpty()) {
            progress.accept(100);
            return document(scan.title(), flatten(scan), List.of());
        }
        if (!ocrClient.isAvailable()) {
            throw new OcrUnavailableException(scannedPages.size());
        }
        if (scannedPages.size() > properties.getMaxOcrPages()) {
            throw new OcrPageLimitExceededException(scannedPages.size(), properties.getMaxOcrPages());
        }
        OcrOutcome outcome = ocrPages(file, scannedPages, progress);
        List<String> warnings = new ArrayList<>(outcome.warnings());
        return document(scan.title(), merge(scan, outcome.blocks()), warnings);
    }

    /** 逐页渲染 + 并发 OCR（渲染串行，模型调用最多 {@code ocr-concurrency} 路）。 */
    private OcrOutcome ocrPages(Path file, List<Integer> pages, IntConsumer progress) throws IOException {
        int concurrency = Math.max(1, Math.min(properties.getOcrConcurrency(), pages.size()));
        ExecutorService pool = Executors.newFixedThreadPool(concurrency);
        Map<Integer, List<TextbookTreeBuilder.Block>> blocks = new HashMap<>();
        List<Integer> failed = new ArrayList<>();
        int done = 0;
        try (PDDocument document = Loader.loadPDF(file.toFile())) {
            PdfPageImageRenderer renderer = new PdfPageImageRenderer(document);
            ExecutorCompletionService<OcrPage> completion = new ExecutorCompletionService<>(pool);
            Deque<Integer> queue = new ArrayDeque<>(pages);
            int inFlight = 0;
            while (!queue.isEmpty() || inFlight > 0) {
                while (inFlight < concurrency && !queue.isEmpty()) {
                    int pageNumber = queue.poll();
                    byte[] jpeg = renderer.jpeg(pageNumber - 1, properties.getOcrDpi());
                    completion.submit(() -> new OcrPage(pageNumber, ocrClient.readPage(jpeg, pageNumber)));
                    inFlight++;
                }
                OcrPage page = await(completion);
                inFlight--;
                done++;
                if (page.blocks().isEmpty()) {
                    failed.add(page.pageNumber());
                } else {
                    blocks.put(page.pageNumber(), page.blocks());
                }
                progress.accept(TEXT_PASS_PERCENT + done * (100 - TEXT_PASS_PERCENT) / pages.size());
            }
        } finally {
            pool.shutdownNow();
        }
        if (blocks.isEmpty()) {
            throw new OcrFailedException();
        }
        List<String> warnings = new ArrayList<>();
        warnings.add("第 " + ranges(pages) + " 页是扫描图片，已用视觉模型逐页识别（共 "
                + pages.size() + " 页），请重点核对文字与标题层级");
        if (!failed.isEmpty()) {
            warnings.add("第 " + ranges(failed) + " 页 OCR 失败，请人工补录");
            log.warn("action=learn_ocr_pages_failed pages={} total={}", failed.size(), pages.size());
        }
        return new OcrOutcome(blocks, warnings);
    }

    private static OcrPage await(ExecutorCompletionService<OcrPage> completion) throws IOException {
        try {
            return completion.take().get();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IOException("ocr interrupted", e);
        } catch (ExecutionException e) {
            throw new IOException("ocr task failed", e.getCause());
        }
    }

    /** 按页序合并：扫描页用 OCR 块（失败页回落到文字层），其余页保持启发式结果。 */
    private static List<TextbookTreeBuilder.Block> merge(PdfTextbookParser.PdfDocumentScan scan,
                                                         Map<Integer, List<TextbookTreeBuilder.Block>> ocrBlocks) {
        List<TextbookTreeBuilder.Block> merged = new ArrayList<>();
        for (PdfTextbookParser.PdfPageScan page : scan.pages()) {
            List<TextbookTreeBuilder.Block> blocks = ocrBlocks.get(page.pageNumber());
            merged.addAll(blocks == null ? page.blocks() : blocks);
        }
        return merged;
    }

    private static List<TextbookTreeBuilder.Block> flatten(PdfTextbookParser.PdfDocumentScan scan) {
        List<TextbookTreeBuilder.Block> blocks = new ArrayList<>();
        for (PdfTextbookParser.PdfPageScan page : scan.pages()) {
            blocks.addAll(page.blocks());
        }
        return blocks;
    }

    /** 没有标题块时给一条提示：PDF 结构千差万别，别让管理员以为解析坏了。 */
    private static LearnParsedDocument document(String title, List<TextbookTreeBuilder.Block> blocks,
                                                List<String> warnings) {
        List<String> all = new ArrayList<>(warnings);
        if (blocks.stream().noneMatch(block -> block.level() > 0)) {
            all.add("未检测到明显的标题字号或编号，已按「全文」单章导入；建议先转成带标题样式的 .docx 再解析");
        }
        return new LearnParsedDocument(title, blocks, all);
    }

    /** 把页码压成区间文案：3–5、8。 */
    private static String ranges(List<Integer> pages) {
        List<Integer> sorted = pages.stream().distinct().sorted().toList();
        StringJoiner joiner = new StringJoiner("、");
        int start = sorted.get(0);
        int previous = start;
        for (int index = 1; index < sorted.size(); index++) {
            int current = sorted.get(index);
            if (current == previous + 1) {
                previous = current;
                continue;
            }
            joiner.add(start == previous ? String.valueOf(start) : start + "–" + previous);
            start = current;
            previous = current;
        }
        joiner.add(start == previous ? String.valueOf(start) : start + "–" + previous);
        return joiner.toString();
    }

    /** 把解析结果组装成与导入请求同构的草稿（学科/年级留空，由管理员填写）。 */
    public LearnTextbookDraft toDraft(LearnParsedDocument parsed) {
        List<LearnTextbookImportRequest.Chapter> chapters =
                KnowledgePointGenerator.apply(TextbookTreeBuilder.build(parsed.blocks()));
        List<String> warnings = new ArrayList<>(parsed.warnings());
        warnings.add("请补全学科与年级：错题定位按「学科 + 年级」精确匹配孩子的生效年级");

        TextbookStructureNormalizer.Report report = parsed.report() == null
                ? TextbookStructureNormalizer.Report.empty() : parsed.report();
        int[] counts = new int[2];
        long charCount = countChapters(chapters, counts);
        if (report.sourceChars() > 0 && charCount * 10 < report.sourceChars() * 9) {
            warnings.add("正文覆盖率偏低（" + charCount + " / " + report.sourceChars()
                    + " 字），请核对是否漏识别了正文或标题层级判定有误");
        }
        LearnTextbookDraft.Stats stats = new LearnTextbookDraft.Stats(
                counts[0], counts[1], charCount, report.sourceChars(),
                report.droppedToc(), report.droppedFront(), report.droppedAuthors(),
                report.demoted(), report.demotedToBody());
        return new LearnTextbookDraft(
                new LearnTextbookImportRequest.Textbook("", "", "", "", truncate(parsed.title(), 200)),
                chapters,
                warnings,
                stats);
    }

    /** 统计章节数（含续章与子章）、知识点数与正文总字数。 */
    private static long countChapters(List<LearnTextbookImportRequest.Chapter> chapters, int[] counts) {
        long chars = 0;
        for (LearnTextbookImportRequest.Chapter chapter : chapters) {
            counts[0]++;
            chars += chapter.content() == null ? 0 : chapter.content().length();
            if (chapter.knowledgePoints() != null) {
                counts[1] += chapter.knowledgePoints().size();
            }
            if (chapter.children() != null) {
                chars += countChapters(chapter.children(), counts);
            }
        }
        return chars;
    }

    private static boolean isContentType(String contentType, String needle) {
        return contentType != null && contentType.toLowerCase(Locale.ROOT).contains(needle);
    }

    private static String stripExtension(String fileName) {
        int dot = fileName.lastIndexOf('.');
        String base = dot > 0 ? fileName.substring(0, dot) : fileName;
        return truncate(base.isBlank() ? "未命名教材" : base, 200);
    }

    private static String truncate(String value, int max) {
        if (value == null) {
            return "";
        }
        String stripped = value.strip();
        return stripped.length() <= max ? stripped : stripped.substring(0, max);
    }

    private record OcrPage(int pageNumber, List<TextbookTreeBuilder.Block> blocks) {
    }

    private record OcrOutcome(Map<Integer, List<TextbookTreeBuilder.Block>> blocks, List<String> warnings) {
    }

    /** 不支持的文件类型：由后台任务转成 400 / FAILED，文案可直接展示。 */
    public static final class UnsupportedDocumentException extends RuntimeException {

        public UnsupportedDocumentException(String message) {
            super(message);
        }
    }

    /** 扫描页需要 OCR，但服务端没有配置视觉模型。 */
    public static final class OcrUnavailableException extends RuntimeException {

        private final int pages;

        OcrUnavailableException(int pages) {
            super("pdf has " + pages + " scanned pages but vision model is not configured");
            this.pages = pages;
        }

        public int pages() {
            return pages;
        }
    }

    /** 需要 OCR 的页数超过单本上限。 */
    public static final class OcrPageLimitExceededException extends RuntimeException {

        private final int pages;
        private final int limit;

        OcrPageLimitExceededException(int pages, int limit) {
            super("pdf needs " + pages + " OCR pages, limit " + limit);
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

    /** 所有扫描页都识别失败（模型不可用或持续返回空）。 */
    public static final class OcrFailedException extends RuntimeException {

        OcrFailedException() {
            super("all scanned pages failed to ocr");
        }
    }
}
