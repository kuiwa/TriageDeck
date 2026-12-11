package com.triagedeck.learn.service;

import java.io.ByteArrayOutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import com.triagedeck.learn.api.LearnTextbookImportRequest;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;

import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.pdfbox.pdmodel.font.Standard14Fonts;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** PDF 解析：按字号识别标题、扫描件识别与进度回调（ADR-0039 / ADR-0041）。 */
class PdfTextbookParserTest {

    @TempDir
    Path tempDir;

    @Test
    void should_detect_large_font_as_heading() throws Exception {
        Path pdf = write("book.pdf", pdf());

        List<Integer> progress = new ArrayList<>();
        LearnParsedDocument parsed = new PdfTextbookParser()
                .parse(pdf, "例题", 100, progress::add);
        List<LearnTextbookImportRequest.Chapter> chapters = TextbookTreeBuilder.build(parsed.blocks());

        assertThat(chapters).isNotEmpty();
        assertThat(chapters.get(0).title()).contains("Chapter One");
        assertThat(progress).isNotEmpty();
        assertThat(progress).isSorted();
    }

    @Test
    void should_reject_when_document_has_more_pages_than_limit() throws Exception {
        Path pdf = write("book.pdf", pdf());

        assertThrows(PdfTextbookParser.PdfPageLimitExceededException.class,
                () -> new PdfTextbookParser().parse(pdf, "例题", 1, null));
    }

    @Test
    void should_report_scanned_pdf_when_no_text_layer() throws Exception {
        Path pdf = write("scan.pdf", blankPdf(2));

        PdfTextbookParser.ScannedPdfException exception = assertThrows(
                PdfTextbookParser.ScannedPdfException.class,
                () -> new PdfTextbookParser().parse(pdf, "扫描件", 100, null));

        assertThat(exception.pages()).isEqualTo(2);
        assertThat(exception.chars()).isZero();
    }

    @Test
    void should_not_flag_single_page_image_pdf_as_scanned() throws Exception {
        Path pdf = write("single.pdf", blankPdf(1));

        // 单页无文字不冒充扫描件：交给「文档里没有可导入的文字」处理
        LearnParsedDocument parsed = new PdfTextbookParser().parse(pdf, "单页", 100, null);

        assertThat(parsed.blocks()).isEmpty();
    }

    private Path write(String name, byte[] bytes) throws Exception {
        Path file = tempDir.resolve(name);
        Files.write(file, bytes);
        return file;
    }

    /** 两页：首页一行大字号标题 + 三行正文字号文本，第二页空白（用于页数上限）。 */
    private static byte[] pdf() throws Exception {
        try (PDDocument document = new PDDocument()) {
            PDPage page = new PDPage();
            document.addPage(page);
            document.addPage(new PDPage());
            try (PDPageContentStream content = new PDPageContentStream(document, page)) {
                content.beginText();
                content.setFont(new PDType1Font(Standard14Fonts.FontName.HELVETICA_BOLD), 20);
                content.newLineAtOffset(72, 700);
                content.showText("Chapter One Fractions");
                content.endText();

                content.beginText();
                content.setFont(new PDType1Font(Standard14Fonts.FontName.HELVETICA), 11);
                content.newLineAtOffset(72, 670);
                content.setLeading(14);
                content.showText("This paragraph explains how decimal multiplication works.");
                content.newLine();
                content.showText("It also lists the common mistakes students make.");
                content.newLine();
                content.showText("Always check the decimal point position at the end.");
                content.endText();
            }
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            document.save(out);
            return out.toByteArray();
        }
    }

    /** 只有空白页（没有文字层），用于扫描件识别。 */
    private static byte[] blankPdf(int pages) throws Exception {
        try (PDDocument document = new PDDocument()) {
            for (int i = 0; i < pages; i++) {
                document.addPage(new PDPage());
            }
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            document.save(out);
            return out.toByteArray();
        }
    }
}
