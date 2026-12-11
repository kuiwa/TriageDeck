package com.triagedeck.learn.service;

import java.io.ByteArrayOutputStream;
import java.util.List;

import com.triagedeck.learn.api.LearnTextbookImportRequest;

import static org.assertj.core.api.Assertions.assertThat;

import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.pdfbox.pdmodel.font.Standard14Fonts;
import org.junit.jupiter.api.Test;

/** PDF 解析：按字号识别标题（启发式，ADR-0039）。 */
class PdfTextbookParserTest {

    @Test
    void should_detect_large_font_as_heading() throws Exception {
        byte[] pdf = pdf();

        LearnParsedDocument parsed = new PdfTextbookParser().parse(pdf, "例题", 100);
        List<LearnTextbookImportRequest.Chapter> chapters = TextbookTreeBuilder.build(parsed.blocks());

        assertThat(chapters).isNotEmpty();
        assertThat(chapters.get(0).title()).contains("Chapter One");
    }

    @Test
    void should_reject_when_document_has_more_pages_than_limit() throws Exception {
        byte[] pdf = pdf();

        org.junit.jupiter.api.Assertions.assertThrows(
                PdfTextbookParser.PdfPageLimitExceededException.class,
                () -> new PdfTextbookParser().parse(pdf, "例题", 1));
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
}
