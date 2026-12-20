package com.triagedeck.learn.service;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import com.triagedeck.learn.api.ExamDocument;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class ExamSectionNormalizerTest {

    @Test
    void should_fill_missing_answer_questions_when_one_numbered_answer_was_split() {
        List<OcrMarkupParser.Block> blocks = List.of(
                new OcrMarkupParser.Block("二、听句子,选择与所听句子内容相符的图片。", 0.05, 0.05, 0.90, 0.02, "title"),
                new OcrMarkupParser.Block("6. C 7. A", 0.10, 0.10, 0.30, 0.02, "text"),
                new OcrMarkupParser.Block("8. D", 0.46, 0.10, 0.12, 0.02, "text"),
                new OcrMarkupParser.Block("9. B 10. E", 0.62, 0.10, 0.30, 0.02, "text"));

        List<ExamDocument.ExamPage> pages = normalize(build(blocks));

        ExamDocument.ExamSection section = pages.get(0).sections().get(0);
        assertThat(section.questions()).extracting(ExamDocument.ExamQuestion::number)
                .containsExactly("6", "7", "8", "9", "10");
        assertThat(section.questions().get(0).blocks()).extracting(ExamDocument.ExamBlock::text)
                .containsExactly("6. C");
        assertThat(section.questions().get(3).blocks()).extracting(ExamDocument.ExamBlock::text)
                .containsExactly("9. B");
        assertThat(section.shared()).extracting(ExamDocument.ExamBlock::text)
                .doesNotContain("6. C 7. A", "9. B 10. E");
    }

    @Test
    void should_create_one_whole_question_for_completion_section_keeping_context_shared() {
        List<OcrMarkupParser.Block> blocks = List.of(
                new OcrMarkupParser.Block("五、完成短文 阅读下面短文,从方框中选出可以填入空白处的最佳选项。", 0.05, 0.45, 0.90, 0.04, "title"),
                new OcrMarkupParser.Block("Today is Teachers' Day. I 26 say thank you to my English teacher.", 0.05, 0.52, 0.90, 0.10, "text"),
                new OcrMarkupParser.Block("We all love 28 because they're fun.", 0.05, 0.64, 0.90, 0.10, "text"),
                new OcrMarkupParser.Block("26. C 27. A 28. E 29. B 30. D", 0.05, 0.76, 0.90, 0.03, "text"));

        List<ExamDocument.ExamPage> pages = normalize(build(blocks));

        ExamDocument.ExamSection section = pages.get(0).sections().stream()
                .filter(item -> item.title().contains("五、完成短文")).findFirst().orElseThrow();
        assertThat(section.questions()).hasSize(1);
        ExamDocument.ExamQuestion question = section.questions().get(0);
        assertThat(question.number()).isEqualTo("26-30");
        assertThat(question.blocks()).extracting(ExamDocument.ExamBlock::text)
                .containsExactly("26. C", "27. A", "28. E", "29. B", "30. D");
        assertThat(section.shared()).extracting(ExamDocument.ExamBlock::text)
                .anyMatch(text -> text.contains("Today is Teachers' Day"))
                .doesNotContain("26. C 27. A 28. E 29. B 30. D");
    }

    @Test
    void should_merge_next_page_intro_and_create_one_whole_dialogue_question() {
        List<OcrMarkupParser.Block> page2 = List.of(
                new OcrMarkupParser.Block("六、补全对话 根据对话内容,从方框中选出适当的选项补全对话。", 0.05, 0.79, 0.90, 0.04, "title"),
                new OcrMarkupParser.Block("A: Hey, Wu Yin. 31", 0.05, 0.84, 0.50, 0.02, "text"),
                new OcrMarkupParser.Block("B: She's my new friend, Cathy. She's nice.", 0.05, 0.87, 0.60, 0.02, "text"),
                new OcrMarkupParser.Block("A: 32", 0.05, 0.90, 0.15, 0.02, "text"));
        List<OcrMarkupParser.Block> page3 = List.of(
                new OcrMarkupParser.Block("32.", 0.05, 0.02, 0.05, 0.02, "text"),
                new OcrMarkupParser.Block("B: She's from London, the UK.", 0.05, 0.05, 0.60, 0.02, "text"),
                new OcrMarkupParser.Block("A: 35", 0.05, 0.20, 0.15, 0.02, "text"),
                new OcrMarkupParser.Block("A. Yes, I'd love to.", 0.05, 0.24, 0.30, 0.02, "text"),
                new OcrMarkupParser.Block("31. D 32. B 33. F 34. C 35. A", 0.05, 0.33, 0.90, 0.03, "text"));
        ExamDocument.ExamPage merged = ExamDocumentMerger.merge(List.of(
                build(page2).get(0), build(page3).get(0))).get(0);

        List<ExamDocument.ExamPage> pages = ExamSectionNormalizer.normalize(List.of(merged));

        ExamDocument.ExamSection section = pages.get(0).sections().stream()
                .filter(item -> item.title().contains("六、补全对话")).findFirst().orElseThrow();
        assertThat(section.questions()).hasSize(1);
        assertThat(section.questions().get(0).number()).isEqualTo("31-35");
        assertThat(section.questions().get(0).blocks()).extracting(ExamDocument.ExamBlock::text)
                .containsExactly("31. D", "32. B", "33. F", "34. C", "35. A");
        assertThat(section.shared()).extracting(ExamDocument.ExamBlock::text)
                .anyMatch(text -> text.contains("B: She's from London"))
                .doesNotContain("31. D 32. B 33. F 34. C 35. A");
        assertThat(pages).hasSize(1);
    }

    @Test
    void should_create_one_whole_cloze_question_from_sequential_blank_numbers() {
        List<OcrMarkupParser.Block> blocks = List.of(
                new OcrMarkupParser.Block("七、完形填空 阅读下面短文,从A、B、C三个选项中选出可以填入空白处的最佳选项。", 0.05, 0.36, 0.90, 0.04, "title"),
                new OcrMarkupParser.Block("Many Chinese people have English names. But some of them are not 36.", 0.05, 0.41, 0.90, 0.04, "text"),
                new OcrMarkupParser.Block("Lindsay works in Shanghai. She 37 many Chinese people with strange names.", 0.05, 0.46, 0.90, 0.10, "text"),
                new OcrMarkupParser.Block("Some have names like Seven (a 38) or Apple. Some have 39 like July.", 0.05, 0.57, 0.90, 0.10, "text"),
                new OcrMarkupParser.Block("Why not give those people some _40_? Then she _41_ a website. _42_ _43_ _44_ _45_", 0.05, 0.68, 0.90, 0.07, "text"));

        List<ExamDocument.ExamPage> pages = normalize(build(blocks));

        ExamDocument.ExamSection section = pages.get(0).sections().stream()
                .filter(item -> item.title().contains("七、完形填空")).findFirst().orElseThrow();
        assertThat(section.questions()).hasSize(1);
        assertThat(section.questions().get(0).number()).isEqualTo("36-45");
        assertThat(section.shared()).extracting(ExamDocument.ExamBlock::text)
                .anyMatch(text -> text.contains("Many Chinese people"));
    }

    @Test
    void should_extract_answer_table_for_fill_in_section() {
        List<OcrMarkupParser.Block> blocks = List.of(
                new OcrMarkupParser.Block("一、短文填空 从下面方框中选出10个单词。", 0.05, 0.05, 0.90, 0.03, "title"),
                new OcrMarkupParser.Block("Do you like music? A boy helps 61 with music.", 0.05, 0.10, 0.90, 0.05, "text"),
                new OcrMarkupParser.Block("<table><tr><td>61.</td><td>them</td><td>62.</td><td>first</td><td>63.</td><td>hobbies</td></tr></table>",
                        0.05, 0.20, 0.90, 0.10, "table"));

        List<ExamDocument.ExamPage> pages = normalize(build(blocks));

        ExamDocument.ExamSection section = pages.get(0).sections().get(0);
        assertThat(section.questions()).hasSize(1);
        assertThat(section.questions().get(0).number()).isEqualTo("61-63");
        assertThat(section.questions().get(0).blocks()).extracting(ExamDocument.ExamBlock::text)
                .containsExactly("61. them", "62. first", "63. hobbies");
        assertThat(section.shared()).extracting(ExamDocument.ExamBlock::kind).doesNotContain("table");
    }

    @Test
    void should_keep_geometry_on_synthesized_question_blocks() {
        List<OcrMarkupParser.Block> blocks = List.of(
                new OcrMarkupParser.Block("五、完成短文 阅读下面短文,从方框中选出可以填入空白处的最佳选项。", 0.05, 0.45, 0.90, 0.04, "title"),
                new OcrMarkupParser.Block("Today is Teachers' Day. I 26 say thank you to my English teacher.", 0.05, 0.52, 0.90, 0.10, "text"),
                new OcrMarkupParser.Block("26. C 27. A 28. E 29. B 30. D", 0.05, 0.76, 0.90, 0.03, "text"));

        List<ExamDocument.ExamPage> pages = normalize(build(blocks));

        ExamDocument.ExamSection section = pages.get(0).sections().stream()
                .filter(item -> item.title().contains("五、完成短文")).findFirst().orElseThrow();
        ExamDocument.ExamBlock block = section.questions().get(0).blocks().get(0);
        assertThat(block.w()).isGreaterThan(0);
        assertThat(block.h()).isGreaterThan(0);
    }

    private static List<ExamDocument.ExamPage> build(List<OcrMarkupParser.Block> blocks) {
        return ExamStructureBuilder.build(UUID.randomUUID(), 1, "p.jpg", blocks, Map.of()).pages();
    }

    private static List<ExamDocument.ExamPage> normalize(List<ExamDocument.ExamPage> pages) {
        return ExamDocumentIds.assignIds(new ExamDocument(ExamDocument.CURRENT_VERSION,
                ExamSectionNormalizer.normalize(pages), List.of(), List.of())).pages();
    }
}
