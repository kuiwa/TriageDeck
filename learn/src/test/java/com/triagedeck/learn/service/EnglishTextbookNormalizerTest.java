package com.triagedeck.learn.service;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

/** 英语教材结构归一（ADR-0046 §2.3）：UNIT / 附录成章，练习题与词表并入正文。 */
class EnglishTextbookNormalizerTest {

    private static TextbookStructureNormalizer.Result normalize(TextbookTreeBuilder.Block... blocks) {
        return EnglishTextbookNormalizer.normalize(List.of(blocks), 0);
    }

    @Test
    void should_only_select_english_books() {
        assertThat(EnglishTextbookNormalizer.matches(List.of(
                new TextbookTreeBuilder.Block(2, "第一单元", ""),
                new TextbookTreeBuilder.Block(2, "第二单元", "")))).isFalse();
        assertThat(EnglishTextbookNormalizer.matches(List.of(
                new TextbookTreeBuilder.Block(1, "UNIT 1 You and Me", ""),
                new TextbookTreeBuilder.Block(1, "UNIT 4 My Favourite Subject", "")))).isTrue();
    }

    @Test
    void should_repair_glued_titles() {
        assertThat(EnglishTextbookNormalizer.repairTitle("UNIT1You and Me"))
                .isEqualTo("UNIT 1 You and Me");
        assertThat(EnglishTextbookNormalizer.repairTitle("UNITFun Clubs5"))
                .isEqualTo("UNIT 5 Fun Clubs");
        assertThat(EnglishTextbookNormalizer.repairTitle("UNIT4My FavouriteSubject"))
                .isEqualTo("UNIT 4 My Favourite Subject");
    }

    @Test
    void should_build_units_and_demote_exercises_to_body() {
        var result = normalize(
                new TextbookTreeBuilder.Block(1, "英语ENGLISH", ""),
                new TextbookTreeBuilder.Block(1, "七年级", ""),
                new TextbookTreeBuilder.Block(1, "UNIT1You and Me", ""),
                new TextbookTreeBuilder.Block(2, "1a Look at the picture. Match the names with the faces.", ""),
                new TextbookTreeBuilder.Block(2, "What do you have?", ""),
                new TextbookTreeBuilder.Block(2, "Listen and circle the letters you hear.", ""),
                new TextbookTreeBuilder.Block(2, "asleep", ""),
                new TextbookTreeBuilder.Block(1, "UNIT4My FavouriteSubject", ""),
                new TextbookTreeBuilder.Block(2, "SECTION A", ""),
                new TextbookTreeBuilder.Block(2, "Why do we learn different subjects?", ""));

        assertThat(result.blocks()).filteredOn(block -> block.level() == 1)
                .extracting(TextbookTreeBuilder.Block::title)
                .containsExactly("UNIT 1 You and Me", "UNIT 4 My Favourite Subject");
        assertThat(result.blocks()).filteredOn(block -> block.level() == 2)
                .extracting(TextbookTreeBuilder.Block::title)
                .containsExactly("What do you have?", "Why do we learn different subjects?");
        // 被降级的标题必须作为正文保留，不能丢字
        assertThat(result.blocks()).filteredOn(block -> block.level() == 0)
                .extracting(TextbookTreeBuilder.Block::text)
                .contains("英语ENGLISH", "七年级", "1a Look at the picture. Match the names with the faces.",
                        "Listen and circle the letters you hear.", "asleep", "SECTION A");
        assertThat(result.report().droppedFront()).isEqualTo(2);
        assertThat(result.report().demotedToBody()).isEqualTo(4);
    }

    @Test
    void should_demote_merged_dictionary_lines() {
        var result = normalize(
                new TextbookTreeBuilder.Block(1, "UNIT 1 You and Me", ""),
                new TextbookTreeBuilder.Block(2, "A asleep sleeping", ""),
                new TextbookTreeBuilder.Block(2, "What do you have?", ""));

        assertThat(result.blocks()).filteredOn(block -> block.level() == 2)
                .extracting(TextbookTreeBuilder.Block::title)
                .containsExactly("What do you have?");
        assertThat(result.blocks()).filteredOn(block -> block.level() == 0)
                .extracting(TextbookTreeBuilder.Block::text)
                .contains("A asleep sleeping");
    }

    @Test
    void should_put_appendices_at_root_and_body_after_listening_scripts() {
        var result = normalize(
                new TextbookTreeBuilder.Block(1, "UNIT 1 You and Me", ""),
                new TextbookTreeBuilder.Block(1, "Listening Scripts", ""),
                new TextbookTreeBuilder.Block(2, "Starter Unit 1 Hello!", ""),
                new TextbookTreeBuilder.Block(2, "Section A, 2c and 2d", ""),
                new TextbookTreeBuilder.Block(1, "Grammar", ""));

        assertThat(result.blocks()).filteredOn(block -> block.level() == 1)
                .extracting(TextbookTreeBuilder.Block::title)
                .containsExactly("UNIT 1 You and Me", "Listening Scripts", "Grammar");
        assertThat(result.blocks()).filteredOn(block -> block.level() == 2).isEmpty();
        assertThat(result.report().demotedToBody()).isEqualTo(2);
    }

    @Test
    void should_warn_about_missing_unit_numbers() {
        var result = normalize(
                new TextbookTreeBuilder.Block(1, "UNIT 1 You and Me", ""),
                new TextbookTreeBuilder.Block(1, "UNIT 3 My School", ""));

        assertThat(result.report().warnings())
                .anyMatch(warning -> warning.contains("UNIT 2"))
                .anyMatch(warning -> warning.contains("重新导出"));
    }

    @Test
    void should_restore_unit_from_cover_page_when_number_is_an_image() {
        var result = normalize(
                new TextbookTreeBuilder.Block(1, "UNIT 1 You and Me", "", 28),
                new TextbookTreeBuilder.Block(2, "In this unit, you will", "", 28),
                new TextbookTreeBuilder.Block(2, "Look and share", "", 28),
                new TextbookTreeBuilder.Block(2, "1a Match the names with the faces.", "", 29),
                // 扉页上的「UNIT 2」是美术字，MinerU 只认出了单元名
                new TextbookTreeBuilder.Block(1, "We’re Family!", "", 36),
                new TextbookTreeBuilder.Block(2, "In this unit, you will", "", 36),
                new TextbookTreeBuilder.Block(2, "UNIT 3 My School", "", 44),
                new TextbookTreeBuilder.Block(2, "In this unit, you will", "", 44));

        assertThat(result.blocks()).filteredOn(block -> block.level() == 1)
                .extracting(TextbookTreeBuilder.Block::title)
                .containsExactly("UNIT 1 You and Me", "UNIT 2 We’re Family!", "UNIT 3 My School");
        // 扉页的其余标题是封面信息，降为正文但不丢字
        assertThat(result.blocks()).filteredOn(block -> block.level() == 0)
                .extracting(TextbookTreeBuilder.Block::text)
                .contains("Look and share", "In this unit, you will");
        assertThat(result.report().warnings())
                .anyMatch(warning -> warning.contains("已按扉页顺序补全单元编号：UNIT 2"))
                .noneMatch(warning -> warning.contains("未识别到 UNIT"));
    }

    @Test
    void should_hint_page_range_when_cover_has_no_text() {
        var result = normalize(
                new TextbookTreeBuilder.Block(1, "UNIT 1 You and Me", "", 3),
                new TextbookTreeBuilder.Block(2, "1a Match the names with the faces.", "", 4),
                new TextbookTreeBuilder.Block(1, "UNIT 3 My School", "", 20));

        assertThat(result.report().warnings())
                .anyMatch(warning -> warning.contains("未识别到 UNIT 2")
                        && warning.contains("第 3 页之后、第 20 页之前")
                        && warning.contains("手工补"));
    }

    @Test
    void should_demote_truncated_sentence_titles() {
        var result = normalize(
                new TextbookTreeBuilder.Block(1, "UNIT 1 You and Me", ""),
                new TextbookTreeBuilder.Block(2, "Email Bill at", ""),
                new TextbookTreeBuilder.Block(2, "Nature Club", ""));

        assertThat(result.blocks()).filteredOn(block -> block.level() == 2)
                .extracting(TextbookTreeBuilder.Block::title)
                .containsExactly("Nature Club");
        assertThat(result.blocks()).filteredOn(block -> block.level() == 0)
                .extracting(TextbookTreeBuilder.Block::text)
                .contains("Email Bill at");
    }

    @Test
    void should_demote_name_labels_that_repeat_in_page_body() {
        var result = normalize(
                new TextbookTreeBuilder.Block(1, "UNIT 1 You and Me", "", 10),
                new TextbookTreeBuilder.Block(2, "Making new friends", "", 33),
                new TextbookTreeBuilder.Block(2, "Pauline Lee", "", 33),
                new TextbookTreeBuilder.Block(0, null, "Hi, I’m Pauline Lee, and I’m 14 years old.", 33),
                new TextbookTreeBuilder.Block(2, "Book Club", "", 33));

        assertThat(result.blocks()).filteredOn(block -> block.level() == 2)
                .extracting(TextbookTreeBuilder.Block::title)
                .containsExactly("Making new friends", "Book Club");
        assertThat(result.blocks()).filteredOn(block -> block.level() == 0)
                .extracting(TextbookTreeBuilder.Block::text)
                .contains("Pauline Lee");
    }
}
