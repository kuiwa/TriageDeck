package com.triagedeck.learn.service;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.triagedeck.learn.api.LearnTextbookImportRequest;
import com.triagedeck.learn.config.LearnProperties;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** 扫描版 PDF 的 OCR 合成：按页判定、页序合并、上限与失败文案（ADR-0042）。 */
class LearnTextbookParseServiceTest {

    private static final String PAGE_JSON = """
            {"blocks":[{"level":1,"text":"第一单元 分数"},{"level":0,"text":"把一个圆平均分成 8 份。"}]}
            """;

    @TempDir
    Path tempDir;

    private LearnProperties properties;
    private StubModelGateway gateway;

    @BeforeEach
    void setUp() {
        properties = new LearnProperties();
        gateway = new StubModelGateway(true, "vision");
    }

    @Test
    void should_ocr_image_only_pdf_and_keep_page_order() throws Exception {
        gateway.replyImages((prompt, image) -> Optional.of(PAGE_JSON));
        Path pdf = write("scan.pdf", PdfFixtures.imagePdf());

        List<Integer> progress = new ArrayList<>();
        LearnParsedDocument parsed = service().parse(pdf, "scan.pdf", "application/pdf", progress::add);
        List<LearnTextbookImportRequest.Chapter> chapters = TextbookTreeBuilder.build(parsed.blocks());

        assertThat(chapters).hasSize(1);
        assertThat(chapters.get(0).title()).isEqualTo("第一单元 分数");
        assertThat(chapters.get(0).content()).contains("平均分成 8 份");
        assertThat(parsed.warnings()).anyMatch(warning -> warning.contains("扫描图片"));
        assertThat(progress.get(progress.size() - 1)).isEqualTo(100);
    }

    @Test
    void should_ocr_only_image_page_in_mixed_document() throws Exception {
        AtomicInteger calls = new AtomicInteger();
        gateway.replyImages((prompt, image) -> {
            calls.incrementAndGet();
            assertThat(prompt).contains("第 2 页");
            return Optional.of(PAGE_JSON);
        });
        Path pdf = write("mixed.pdf", PdfFixtures.mixedPdf());

        LearnParsedDocument parsed = service().parse(pdf, "mixed.pdf", "application/pdf", null);
        String text = parsed.blocks().stream()
                .map(block -> block.level() > 0 ? block.title() : block.text())
                .reduce("", (left, right) -> left + "\n" + right);

        assertThat(calls).hasValue(1);
        assertThat(text).contains("Chapter Two Division").contains("第一单元 分数");
        assertThat(parsed.warnings()).anyMatch(warning -> warning.contains("第 2 页是扫描图片"));
    }

    @Test
    void should_fail_with_actionable_error_when_vision_model_is_missing() throws Exception {
        gateway = new StubModelGateway(true, "");
        Path pdf = write("scan.pdf", PdfFixtures.imagePdf());

        assertThatThrownBy(() -> service().parse(pdf, "scan.pdf", "application/pdf", null))
                .isInstanceOfSatisfying(LearnTextbookParseService.OcrUnavailableException.class,
                        exception -> assertThat(exception.pages()).isEqualTo(1));
    }

    @Test
    void should_fail_when_ocr_pages_exceed_limit() throws Exception {
        properties.setMaxOcrPages(0);
        Path pdf = write("scan.pdf", PdfFixtures.imagePdf());

        assertThatThrownBy(() -> service().parse(pdf, "scan.pdf", "application/pdf", null))
                .isInstanceOfSatisfying(LearnTextbookParseService.OcrPageLimitExceededException.class,
                        exception -> {
                            assertThat(exception.pages()).isEqualTo(1);
                            assertThat(exception.limit()).isZero();
                        });
    }

    @Test
    void should_fail_when_all_scanned_pages_are_unusable() throws Exception {
        gateway.replyImages((prompt, image) -> Optional.empty());
        Path pdf = write("scan.pdf", PdfFixtures.imagePdf());

        assertThatThrownBy(() -> service().parse(pdf, "scan.pdf", "application/pdf", null))
                .isInstanceOf(LearnTextbookParseService.OcrFailedException.class);
    }

    @Test
    void should_keep_text_layer_pdf_without_calling_vision_model() throws Exception {
        AtomicInteger calls = new AtomicInteger();
        gateway.replyImages((prompt, image) -> {
            calls.incrementAndGet();
            return Optional.of(PAGE_JSON);
        });
        Path pdf = write("book.pdf", PdfFixtures.textPdf());

        LearnParsedDocument parsed = service().parse(pdf, "book.pdf", "application/pdf", null);

        assertThat(calls).hasValue(0);
        assertThat(parsed.blocks()).isNotEmpty();
        assertThat(parsed.warnings()).noneMatch(warning -> warning.contains("扫描图片"));
    }

    private LearnTextbookParseService service() {
        return new LearnTextbookParseService(properties,
                new VisionOcrClient(gateway, new ObjectMapper()), new ObjectMapper());
    }

    private Path write(String name, byte[] bytes) throws Exception {
        Path file = tempDir.resolve(name);
        Files.write(file, bytes);
        return file;
    }
}
