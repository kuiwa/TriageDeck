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
        List<ExamDocument.ExamSection> all = page.sections();
        assertThat(all).hasSize(4);

        ExamDocument.ExamSection part = all.get(0);
        assertThat(part.kind()).isEqualTo("part");
        assertThat(part.title()).contains("第一部分 听力");

        ExamDocument.ExamSection first = all.get(1);
        assertThat(first.title()).contains("一、听句子");
        assertThat(first.questions()).extracting(ExamDocument.ExamQuestion::number)
                .containsExactly("1", "2");
        assertThat(first.questions()).allSatisfy(question -> assertThat(question.id()).isNotNull());
        assertThat(first.questions().get(0).blocks()).allSatisfy(block -> assertThat(block.id()).isNotNull());
        ExamDocument.ExamBlock imageBlock = first.questions().get(1).blocks().stream()
                .filter(block -> "image".equals(block.kind())).findFirst().orElseThrow();
        assertThat(imageBlock.assetId()).isEqualTo(assetId);
        assertThat(first.shared()).extracting(ExamDocument.ExamBlock::kind).contains("shared");

        ExamDocument.ExamSection second = all.get(2);
        assertThat(second.title()).contains("二、听对话");
        assertThat(second.shared()).anyMatch(block -> block.text().contains("听第1段对话"));
        assertThat(second.questions()).hasSize(1);
        assertThat(second.questions().get(0).number()).isEqualTo("11");

        ExamDocument.ExamSection third = all.get(3);
        assertThat(third.questions()).hasSize(1);
        assertThat(third.questions().get(0).blocks())
                .anyMatch(block -> "table".equals(block.kind()) && block.text().contains("<table>"));
    }

    @Test
    void should_recognize_question_when_handwritten_letter_prefix_lost_parentheses() {
        List<OcrMarkupParser.Block> blocks = List.of(
                new OcrMarkupParser.Block("三、听对话,根据对话内容及问题选择正确答案。", 0.05, 0.05, 0.90, 0.02, "title"),
                new OcrMarkupParser.Block("听第1段对话，回答第11、12小题。", 0.05, 0.08, 0.60, 0.02, "text"),
                new OcrMarkupParser.Block("B11. What's Sarah like?", 0.05, 0.10, 0.45, 0.02, "text"),
                new OcrMarkupParser.Block("A. She's tall.", 0.05, 0.12, 0.35, 0.02, "text"),
                new OcrMarkupParser.Block("B. She's short.", 0.46, 0.12, 0.35, 0.02, "text"),
                new OcrMarkupParser.Block("(A)12. Where is Sarah from?", 0.05, 0.14, 0.45, 0.02, "text"),
                new OcrMarkupParser.Block("A. Australia.", 0.05, 0.16, 0.30, 0.02, "text"),
                new OcrMarkupParser.Block("B. China.", 0.46, 0.16, 0.30, 0.02, "text"));

        ExamDocument doc = ExamStructureBuilder.build(UUID.randomUUID(), 1, "p1.jpg", blocks, Map.of());

        ExamDocument.ExamSection section = doc.pages().get(0).sections().stream()
                .filter(item -> item.title().contains("三、听对话")).findFirst().orElseThrow();
        assertThat(section.questions()).extracting(ExamDocument.ExamQuestion::number)
                .containsExactly("11", "12");
        assertThat(section.questions().get(0).blocks()).extracting(ExamDocument.ExamBlock::text)
                .contains("B11. What's Sarah like?", "A. She's tall.", "B. She's short.");
        assertThat(section.questions().get(1).blocks()).extracting(ExamDocument.ExamBlock::text)
                .contains("(A)12. Where is Sarah from?", "A. Australia.", "B. China.");
    }

    @Test
    void should_treat_zero_in_parentheses_as_handwritten_mark_not_question_number() {
        List<OcrMarkupParser.Block> blocks = List.of(
                new OcrMarkupParser.Block("一、听句子,选择正确答语。", 0.05, 0.05, 0.90, 0.02, "title"),
                new OcrMarkupParser.Block("(0) 4. A. I'm sorry, Mr Lee.", 0.05, 0.10, 0.60, 0.02, "text"),
                new OcrMarkupParser.Block("B. You're welcome, Mr Lee.", 0.53, 0.10, 0.35, 0.02, "text"),
                new OcrMarkupParser.Block("(A) 5. A. Oh, my mistake.", 0.05, 0.14, 0.60, 0.02, "text"));

        ExamDocument doc = ExamStructureBuilder.build(UUID.randomUUID(), 1, "p1.jpg", blocks, Map.of());

        ExamDocument.ExamSection section = doc.pages().get(0).sections().stream()
                .filter(item -> item.title().contains("一、听句子")).findFirst().orElseThrow();
        assertThat(section.questions()).extracting(ExamDocument.ExamQuestion::number)
                .containsExactly("4", "5");
        assertThat(section.questions().get(0).blocks()).extracting(ExamDocument.ExamBlock::text)
                .contains("(0) 4. A. I'm sorry, Mr Lee.", "B. You're welcome, Mr Lee.");
    }

    @Test
    void should_recognize_answer_line_without_numbered_questions() {
        assertThat(ExamStructureBuilder.isAnswerLine("6. 7. B 8. A 9. D 10. C")).isTrue();
        assertThat(ExamStructureBuilder.isAnswerLine("26. C 27. A 28. E 29. B 30. D")).isTrue();
        assertThat(ExamStructureBuilder.isAnswerLine("1. 3.5×4=?")).isFalse();
        assertThat(ExamStructureBuilder.isAnswerLine("A. Chinese. B. Geography.")).isFalse();
    }

    @Test
    void should_not_split_dialogue_numbers_or_merge_option_columns_into_last_question() {
        List<OcrMarkupParser.Block> blocks = List.of(
                new OcrMarkupParser.Block("A: 32", 0.02, 0.05, 0.2, 0.02, "text"),
                new OcrMarkupParser.Block("B: She's from London.", 0.02, 0.08, 0.6, 0.02, "text"),
                new OcrMarkupParser.Block("31. D 32. B 33. F", 0.03, 0.10, 0.9, 0.02, "text"),
                new OcrMarkupParser.Block("七、完形填空 阅读下面短文。", 0.03, 0.13, 0.9, 0.03, "title"),
                new OcrMarkupParser.Block("Many Chinese people have English names.", 0.03, 0.17, 0.9, 0.04, "text"),
                new OcrMarkupParser.Block("(A)36. A. full", 0.06, 0.22, 0.2, 0.02, "text"),
                new OcrMarkupParser.Block("(C)37. A. finds", 0.06, 0.24, 0.2, 0.02, "text"),
                new OcrMarkupParser.Block("B. good", 0.44, 0.22, 0.1, 0.02, "text"),
                new OcrMarkupParser.Block("B. counts", 0.44, 0.24, 0.1, 0.02, "text"),
                new OcrMarkupParser.Block("C. big", 0.74, 0.22, 0.1, 0.02, "text"),
                new OcrMarkupParser.Block("C. makes", 0.74, 0.24, 0.1, 0.02, "text"));

        ExamDocument doc = ExamStructureBuilder.build(UUID.randomUUID(), 3, "p3.jpg", blocks, Map.of());

        List<ExamDocument.ExamSection> all = doc.pages().get(0).sections();
        ExamDocument.ExamSection cloze = all.stream()
                .filter(section -> section.title().contains("七、完形填空")).findFirst().orElseThrow();
        assertThat(cloze.questions()).extracting(ExamDocument.ExamQuestion::number)
                .containsExactly("36", "37");
        assertThat(cloze.questions().get(0).blocks()).extracting(ExamDocument.ExamBlock::text)
                .contains("(A)36. A. full", "B. good", "C. big");
        assertThat(cloze.questions().get(1).blocks()).extracting(ExamDocument.ExamBlock::text)
                .contains("(C)37. A. finds", "B. counts", "C. makes");
        assertThat(all.stream().anyMatch(section -> section.title().isBlank()
                && section.questions().stream().anyMatch(q -> "32".equals(q.number())))).isFalse();
    }

    @Test
    void should_merge_same_section_across_pages_and_keep_materials_separate() {
        List<OcrMarkupParser.Block> page2 = List.of(
                new OcrMarkupParser.Block("五、完成短文 阅读下面短文", 0.05, 0.10, 0.9, 0.03, "title"),
                new OcrMarkupParser.Block("Today is Teachers' Day. I 26 say thank you.", 0.05, 0.14, 0.9, 0.05, "text"),
                new OcrMarkupParser.Block("26. C 27. A 28. E 29. B 30. D", 0.05, 0.20, 0.9, 0.02, "text"),
                new OcrMarkupParser.Block("六、补全对话 根据对话内容", 0.05, 0.24, 0.9, 0.03, "title"),
                new OcrMarkupParser.Block("A: Hey, Wu Yin. 31", 0.05, 0.28, 0.5, 0.02, "text"),
                new OcrMarkupParser.Block("B: She's my new friend, Cathy.", 0.05, 0.31, 0.7, 0.02, "text"));
        List<OcrMarkupParser.Block> page3 = List.of(
                new OcrMarkupParser.Block("A: 32", 0.02, 0.05, 0.2, 0.02, "text"),
                new OcrMarkupParser.Block("B: She's from London, the UK.", 0.02, 0.08, 0.6, 0.02, "text"),
                new OcrMarkupParser.Block("32.", 0.07, 0.12, 0.05, 0.02, "text"),
                new OcrMarkupParser.Block("31. D 32. B 33. F 34. C 35. A", 0.03, 0.18, 0.9, 0.02, "text"),
                new OcrMarkupParser.Block("七、完形填空 阅读下面短文", 0.03, 0.22, 0.9, 0.03, "title"),
                new OcrMarkupParser.Block("(A)36. A. full", 0.06, 0.28, 0.2, 0.02, "text"),
                new OcrMarkupParser.Block("B. good", 0.44, 0.28, 0.1, 0.02, "text"),
                new OcrMarkupParser.Block("C. big", 0.74, 0.28, 0.1, 0.02, "text"));
        ExamDocument d2 = ExamStructureBuilder.build(UUID.randomUUID(), 2, "p2.jpg", page2, Map.of());
        ExamDocument d3 = ExamStructureBuilder.build(UUID.randomUUID(), 3, "p3.jpg", page3, Map.of());
        List<ExamDocument.ExamPage> merged = ExamDocumentMerger.merge(List.of(d2.pages().get(0), d3.pages().get(0)));

        ExamDocument.ExamSection six = merged.get(0).sections().stream()
                .filter(section -> section.title().contains("六、补全对话")).findFirst().orElseThrow();
        assertThat(six.shared()).isNotEmpty();
        assertThat(six.questions()).extracting(ExamDocument.ExamQuestion::number).doesNotContain("32");
        assertThat(merged.get(1).sections()).extracting(ExamDocument.ExamSection::title)
                .allMatch(title -> !title.isBlank());
        ExamDocument.ExamSection cloze = merged.get(1).sections().stream()
                .filter(section -> section.title().contains("七、完形填空")).findFirst().orElseThrow();
        assertThat(cloze.questions()).hasSize(1);
        assertThat(cloze.questions().get(0).blocks()).extracting(ExamDocument.ExamBlock::text)
                .contains("(A)36. A. full", "B. good", "C. big");
    }
}
