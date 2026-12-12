package com.triagedeck.learn.service;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import com.triagedeck.learn.api.LearnTextbookImportRequest;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** PDF 逐页扫描：字号标题、页数上限、扫描页判定（ADR-0039 / ADR-0041 / ADR-0042）。 */
class PdfTextbookParserTest {

    @TempDir
    Path tempDir;

    @Test
    void should_detect_large_font_as_heading() throws Exception {
        Path pdf = write("book.pdf", PdfFixtures.textPdf());

        List<Integer> progress = new ArrayList<>();
        PdfTextbookParser.PdfDocumentScan scan = new PdfTextbookParser()
                .scan(pdf, "例题", 100, progress::add);
        List<LearnTextbookImportRequest.Chapter> chapters = TextbookTreeBuilder.build(flatten(scan));

        assertThat(chapters).isNotEmpty();
        assertThat(chapters.get(0).title()).contains("Chapter One");
        assertThat(progress).isNotEmpty();
        assertThat(progress).isSorted();
        assertThat(progress.get(progress.size() - 1)).isEqualTo(100);
    }

    @Test
    void should_report_text_chars_per_page() throws Exception {
        Path pdf = write("book.pdf", PdfFixtures.textPdf());

        PdfTextbookParser.PdfDocumentScan scan = new PdfTextbookParser().scan(pdf, "例题", 100, null);

        assertThat(scan.pageCount()).isEqualTo(2);
        assertThat(scan.pages().get(0).charCount()).isPositive();
        assertThat(scan.pages().get(0).hasImage()).isFalse();
        assertThat(scan.pages().get(1).charCount()).isZero();
    }

    @Test
    void should_reject_when_document_has_more_pages_than_limit() throws Exception {
        Path pdf = write("book.pdf", PdfFixtures.textPdf());

        assertThrows(PdfTextbookParser.PdfPageLimitExceededException.class,
                () -> new PdfTextbookParser().scan(pdf, "例题", 1, null));
    }

    @Test
    void should_not_treat_blank_page_as_scanned() throws Exception {
        Path pdf = write("blank.pdf", PdfFixtures.blankPdf(2));

        PdfTextbookParser.PdfDocumentScan scan = new PdfTextbookParser().scan(pdf, "空白", 100, null);

        assertThat(scan.pages()).allSatisfy(page -> {
            assertThat(page.charCount()).isZero();
            assertThat(page.hasImage()).isFalse();
        });
    }

    @Test
    void should_flag_image_only_page_as_scanned() throws Exception {
        Path pdf = write("scan.pdf", PdfFixtures.imagePdf());

        PdfTextbookParser.PdfDocumentScan scan = new PdfTextbookParser().scan(pdf, "扫描件", 100, null);

        assertThat(scan.pages()).hasSize(1);
        assertThat(scan.pages().get(0).charCount()).isZero();
        assertThat(scan.pages().get(0).hasImage()).isTrue();
    }

    @Test
    void should_mark_only_image_page_in_mixed_document() throws Exception {
        Path pdf = write("mixed.pdf", PdfFixtures.mixedPdf());

        PdfTextbookParser.PdfDocumentScan scan = new PdfTextbookParser().scan(pdf, "混合", 100, null);

        assertThat(scan.pages().get(0).charCount()).isPositive();
        assertThat(scan.pages().get(0).hasImage()).isFalse();
        assertThat(scan.pages().get(1).charCount()).isZero();
        assertThat(scan.pages().get(1).hasImage()).isTrue();
    }

    private static List<TextbookTreeBuilder.Block> flatten(PdfTextbookParser.PdfDocumentScan scan) {
        List<TextbookTreeBuilder.Block> blocks = new ArrayList<>();
        scan.pages().forEach(page -> blocks.addAll(page.blocks()));
        return blocks;
    }

    private Path write(String name, byte[] bytes) throws Exception {
        Path file = tempDir.resolve(name);
        Files.write(file, bytes);
        return file;
    }
}
