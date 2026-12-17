package com.triagedeck.learn.service;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import com.triagedeck.learn.api.ExamDocument;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class ExamStructureBuilderTest {

    @Test
    void should_build_sections_shared_materials_and_questions() {
        UUID assetId = UUID.randomUUID();
        OcrMarkupParser.Block image = new OcrMarkupParser.Block("", 0.05, 0.20, 0.90, 0.10, "image");
        List<OcrMarkupParser.Block> blocks = List.of(
                new OcrMarkupParser.Block("七上 Unit 4", 0.05, 0.01, 0.50, 0.02, "title"),
                new OcrMarkupParser.Block("第一部分 听力", 0.05, 0.05, 0.50, 0.02, "title"),
                new OcrMarkupParser.Block("一、听句子,选择正确答语。", 0.05, 0.08, 0.80, 0.02, "text"),
                new OcrMarkupParser.Block("(A) 1. A. Let's go. B. I want it.", 0.05, 0.12, 0.90, 0.02, "text"),
                new OcrMarkupParser.Block("(B) 2. A. Yes. B. Sure.", 0.05, 0.15, 0.90, 0.02, "text"),
                image,
                new OcrMarkupParser.Block("6. 7. B 8. A 9. D 10. C", 0.05, 0.32, 0.90, 0.02, "text"),
                new OcrMarkupParser.Block("二、听对话,根据对话内容及问题选择正确答案。", 0.05, 0.36, 0.90, 0.02, "text"),
                new OcrMarkupParser.Block("听第1段对话,回答第11、12题。", 0.05, 0.40, 0.50, 0.02, "text"),
                new OcrMarkupParser.Block("(B) 11. What's Andy's favourite subject?", 0.05, 0.44, 0.90, 0.02, "text"),
                new OcrMarkupParser.Block("A. Chinese. B. Geography. C. PE.", 0.05, 0.47, 0.90, 0.02, "text"),
                new OcrMarkupParser.Block("四、听短文,完成图表。", 0.05, 0.50, 0.90, 0.02, "text"),
                new OcrMarkupParser.Block("(21) The two friends", 0.05, 0.54, 0.90, 0.02, "text"),
                new OcrMarkupParser.Block("<table><tr><td>Name</td><td>Age</td></tr></table>",
                        0.05, 0.58, 0.90, 0.10, "table"),
                new OcrMarkupParser.Block("3", 0.46, 0.95, 0.01, 0.01, "page_number"));

        ExamDocument document = ExamStructureBuilder.build(UUID.randomUUID(), 1, "page.jpg", blocks,
                Map.of(ExamStructureBuilder.blockKey(image), assetId));

        assertThat(document.pages()).hasSize(1);
        ExamDocument.ExamPage page = document.pages().get(0);
        assertThat(page.decorations()).extracting(ExamDocument.ExamBlock::type).containsExactly("page_number");
        assertThat(page.intro()).extracting(ExamDocument.ExamBlock::text).contains("七上 Unit 4");
        assertThat(page.sections()).hasSize(4);

        ExamDocument.ExamSection listening = page.sections().get(0);
        assertThat(listening.title()).contains("第一部分 听力");
        ExamDocument.ExamSection first = page.sections().get(1);
        assertThat(first.title()).contains("一、听句子");
        assertThat(first.questions()).extracting(ExamDocument.ExamQuestion::number)
                .containsExactly("1", "2");
        assertThat(first.questions()).allSatisfy(question -> assertThat(question.id()).isNotNull());
        assertThat(first.questions().get(0).blocks()).allSatisfy(block -> assertThat(block.id()).isNotNull());
        ExamDocument.ExamBlock imageBlock = first.questions().get(1).blocks().stream()
                .filter(block -> "image".equals(block.kind())).findFirst().orElseThrow();
        assertThat(imageBlock.assetId()).isEqualTo(assetId);
        assertThat(first.shared()).extracting(ExamDocument.ExamBlock::kind).contains("shared");

        ExamDocument.ExamSection second = page.sections().get(2);
        assertThat(second.title()).contains("二、听对话");
        assertThat(second.shared()).anyMatch(block -> block.text().contains("听第1段对话"));
        assertThat(second.questions()).hasSize(1);
        assertThat(second.questions().get(0).number()).isEqualTo("11");

        ExamDocument.ExamSection third = page.sections().get(3);
        assertThat(third.questions()).hasSize(1);
        assertThat(third.questions().get(0).blocks())
                .anyMatch(block -> "table".equals(block.kind()) && block.text().contains("<table>"));
    }

    @Test
    void should_recognize_answer_line_without_numbered_questions() {
        assertThat(ExamStructureBuilder.isAnswerLine("6. 7. B 8. A 9. D 10. C")).isTrue();
        assertThat(ExamStructureBuilder.isAnswerLine("1. 3.5×4=?")).isFalse();
        assertThat(ExamStructureBuilder.isAnswerLine("A. Chinese. B. Geography.")).isFalse();
    }
}
