package com.triagedeck.learn.service;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.util.ArrayList;
import java.util.List;

import com.triagedeck.learn.api.LearnTextbookImportRequest;

import static org.assertj.core.api.Assertions.assertThat;

import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.apache.poi.xwpf.usermodel.XWPFParagraph;
import org.junit.jupiter.api.Test;

/** docx 解析：标题样式 → 章节树（ADR-0039）。 */
class DocxTextbookParserTest {

    @Test
    void should_build_chapter_tree_from_heading_styles() throws Exception {
        byte[] docx = docx(
                paragraph("第一单元 小数乘法", "Heading1"),
                paragraph("先按整数乘法计算，再点小数点。", null),
                paragraph("1.1 小数乘整数", "Heading2"),
                paragraph("3.5 × 4 = 14。", null),
                paragraph("1.2 小数乘小数", "Heading2"),
                paragraph("0.8 × 0.6 = 0.48。", null));

        LearnParsedDocument parsed = new DocxTextbookParser().parse(new ByteArrayInputStream(docx), "教材", 8_000_000, null);
        List<LearnTextbookImportRequest.Chapter> chapters = TextbookTreeBuilder.build(parsed.blocks());

        assertThat(chapters).hasSize(1);
        LearnTextbookImportRequest.Chapter unit = chapters.get(0);
        assertThat(unit.title()).isEqualTo("第一单元 小数乘法");
        assertThat(unit.content()).contains("先按整数乘法计算");
        assertThat(unit.children()).hasSize(2);
        assertThat(unit.children().get(0).title()).isEqualTo("1.1 小数乘整数");
        assertThat(unit.children().get(0).content()).contains("3.5 × 4 = 14");
        assertThat(parsed.warnings()).isEmpty();
    }

    @Test
    void should_warn_and_fall_back_to_single_chapter_without_headings() throws Exception {
        byte[] docx = docx(paragraph("没有任何标题样式的正文。", null));

        LearnParsedDocument parsed = new DocxTextbookParser().parse(new ByteArrayInputStream(docx), "教材", 8_000_000, null);
        List<LearnTextbookImportRequest.Chapter> chapters = TextbookTreeBuilder.build(parsed.blocks());

        assertThat(chapters).hasSize(1);
        assertThat(chapters.get(0).title()).isEqualTo("全文");
        assertThat(parsed.warnings()).anyMatch(w -> w.contains("未检测到标题"));
    }

    @Test
    void should_detect_numbered_headings_without_styles() throws Exception {
        byte[] docx = docx(
                paragraph("第二单元 位置与方向", null),
                paragraph("2.1 认识东南西北", null),
                paragraph("地图上北下南。", null));

        LearnParsedDocument parsed = new DocxTextbookParser().parse(new ByteArrayInputStream(docx), "教材", 8_000_000, null);
        List<LearnTextbookImportRequest.Chapter> chapters = TextbookTreeBuilder.build(parsed.blocks());

        assertThat(chapters).hasSize(1);
        assertThat(chapters.get(0).title()).isEqualTo("第二单元 位置与方向");
        assertThat(chapters.get(0).children()).hasSize(1);
        assertThat(chapters.get(0).children().get(0).title()).isEqualTo("2.1 认识东南西北");
    }

    @Test
    void should_report_progress_up_to_one_hundred() throws Exception {
        byte[] docx = docx(paragraph("第一单元 小数乘法", "Heading1"), paragraph("正文。", null));
        List<Integer> progress = new ArrayList<>();

        new DocxTextbookParser().parse(new ByteArrayInputStream(docx), "教材", 8_000_000, progress::add);

        assertThat(progress).isNotEmpty();
        assertThat(progress).isSorted();
        assertThat(progress.get(progress.size() - 1)).isEqualTo(100);
    }

    @Test
    void should_reject_document_when_text_exceeds_limit() throws Exception {
        byte[] docx = docx(paragraph("这一段的正文明显超过十个字符。", null));

        DocxTextbookParser.TextTooLargeException exception = org.junit.jupiter.api.Assertions.assertThrows(
                DocxTextbookParser.TextTooLargeException.class,
                () -> new DocxTextbookParser().parse(new ByteArrayInputStream(docx), "教材", 10, null));

        assertThat(exception.limit()).isEqualTo(10);
    }

    private record Item(String text, String style) {
    }

    private static Item paragraph(String text, String style) {
        return new Item(text, style);
    }

    private static byte[] docx(Item... items) throws Exception {
        try (XWPFDocument document = new XWPFDocument()) {
            for (Item item : items) {
                XWPFParagraph target = document.createParagraph();
                target.createRun().setText(item.text());
                if (item.style() != null) {
                    target.setStyle(item.style());
                }
            }
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            document.write(out);
            return out.toByteArray();
        }
    }
}
