package com.triagedeck.learn.service;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

/** 语义分层规则（ADR-0045 §2）：目录、前置页、作者行、单元/课文/栏目。 */
class TextbookStructureNormalizerTest {

    private static TextbookStructureNormalizer.Result normalize(TextbookTreeBuilder.Block... blocks) {
        return TextbookStructureNormalizer.normalize(List.of(blocks));
    }

    @Test
    void should_skip_toc_and_front_matter_before_first_unit() {
        var result = normalize(
                new TextbookTreeBuilder.Block(1, "语文", ""),
                new TextbookTreeBuilder.Block(1, "目 录", ""),
                new TextbookTreeBuilder.Block(0, null, "第一单元 阅读 1 春 …… 2"),
                new TextbookTreeBuilder.Block(2, "第一单元", ""),
                new TextbookTreeBuilder.Block(2, "1 春", ""),
                new TextbookTreeBuilder.Block(0, null, "盼望着，盼望着，东风来了。"),
                new TextbookTreeBuilder.Block(2, "第二单元", ""),
                new TextbookTreeBuilder.Block(2, "5 秋天的怀念", ""));

        assertThat(result.blocks()).extracting(TextbookTreeBuilder.Block::title)
                .containsExactly("第一单元", "1 春", null, "第二单元", "5 秋天的怀念");
        assertThat(result.blocks()).filteredOn(block -> block.level() == 0)
                .extracting(TextbookTreeBuilder.Block::text)
                .containsExactly("盼望着，盼望着，东风来了。");
        assertThat(result.report().droppedToc()).isEqualTo(2);
        assertThat(result.report().droppedFront()).isEqualTo(1);
    }

    @Test
    void should_treat_unit_heading_as_unit_not_author() {
        // 规则顺序回归：先判单元再判作者，否则「第二单元」会被 2-5 汉字规则吃掉
        var result = normalize(
                new TextbookTreeBuilder.Block(2, "第一单元", ""),
                new TextbookTreeBuilder.Block(2, "1 春", ""),
                new TextbookTreeBuilder.Block(2, "第二单元", ""),
                new TextbookTreeBuilder.Block(2, "5 秋天的怀念", ""));

        assertThat(result.blocks()).filteredOn(block -> block.level() == 1)
                .extracting(TextbookTreeBuilder.Block::title)
                .containsExactly("第一单元", "第二单元");
        assertThat(result.report().droppedAuthors()).isZero();
    }

    @Test
    void should_drop_author_line_between_lesson_and_column() {
        var result = normalize(
                new TextbookTreeBuilder.Block(2, "第一单元", ""),
                new TextbookTreeBuilder.Block(2, "1 春", ""),
                new TextbookTreeBuilder.Block(1, "朱自清", ""),
                new TextbookTreeBuilder.Block(2, "预 习", ""),
                new TextbookTreeBuilder.Block(2, "第二单元", ""),
                new TextbookTreeBuilder.Block(2, "5 秋天的怀念", ""));

        assertThat(result.blocks()).extracting(TextbookTreeBuilder.Block::title)
                .containsExactly("第一单元", "1 春", "预习", "第二单元", "5 秋天的怀念");
        assertThat(result.report().droppedAuthors()).isEqualTo(1);
    }

    @Test
    void should_keep_two_character_poem_titles_after_verse_lesson() {
        // 回归：观沧海 / 咏雪 都是 2–5 个汉字，旧的「汉字即作者」规则会把它们删掉
        var result = normalize(
                new TextbookTreeBuilder.Block(2, "第一单元", ""),
                new TextbookTreeBuilder.Block(2, "4 古代诗歌四首", ""),
                new TextbookTreeBuilder.Block(2, "预 习", ""),
                new TextbookTreeBuilder.Block(2, "观沧海", ""),
                new TextbookTreeBuilder.Block(2, "次北固山下", ""),
                new TextbookTreeBuilder.Block(2, "闻王昌龄左迁龙标遥有此寄", ""),
                new TextbookTreeBuilder.Block(2, "思考·探究·积累", ""),
                new TextbookTreeBuilder.Block(2, "第二单元", ""),
                new TextbookTreeBuilder.Block(2, "8《世说新语》二则", ""),
                new TextbookTreeBuilder.Block(2, "咏 雪", ""),
                new TextbookTreeBuilder.Block(2, "陈太丘与友期行", ""));

        assertThat(result.blocks()).filteredOn(block -> block.level() == 3)
                .extracting(TextbookTreeBuilder.Block::title)
                .contains("观沧海", "次北固山下", "闻王昌龄左迁龙标遥有此寄", "咏雪", "陈太丘与友期行");
        assertThat(result.report().droppedAuthors()).isZero();
    }

    @Test
    void should_join_em_spaces_inside_titles() {
        var result = normalize(
                new TextbookTreeBuilder.Block(2, "第一单元", ""),
                new TextbookTreeBuilder.Block(2, "1 春", ""),
                new TextbookTreeBuilder.Block(2, "咏\u2003 雪", ""),
                new TextbookTreeBuilder.Block(2, "第二单元", ""),
                new TextbookTreeBuilder.Block(2, "2 济南的冬天", ""));

        assertThat(result.blocks()).extracting(TextbookTreeBuilder.Block::title)
                .contains("咏雪");
        assertThat(result.blocks()).extracting(TextbookTreeBuilder.Block::title)
                .noneMatch(title -> title != null && title.contains("\u2003"));
    }

    @Test
    void should_strip_superscript_after_punctuation() {
        var result = normalize(
                new TextbookTreeBuilder.Block(2, "第一单元", ""),
                new TextbookTreeBuilder.Block(2, "1 春", ""),
                new TextbookTreeBuilder.Block(2, "十一月四日风雨大作（其二）a 陆游", ""),
                new TextbookTreeBuilder.Block(2, "第二单元", ""),
                new TextbookTreeBuilder.Block(2, "2 济南的冬天", ""));

        assertThat(result.blocks()).extracting(TextbookTreeBuilder.Block::title)
                .contains("十一月四日风雨大作（其二） 陆游");
    }

    @Test
    void should_promote_appendix_to_root() {
        var result = normalize(
                new TextbookTreeBuilder.Block(2, "第五单元", ""),
                new TextbookTreeBuilder.Block(2, "17 猫", ""),
                new TextbookTreeBuilder.Block(2, "第六单元", ""),
                new TextbookTreeBuilder.Block(2, "24 寓言四则", ""),
                new TextbookTreeBuilder.Block(2, "后 记", ""));

        assertThat(result.blocks()).filteredOn(block -> block.level() == 1)
                .extracting(TextbookTreeBuilder.Block::title)
                .containsExactly("第五单元", "第六单元", "后记");
    }

    @Test
    void should_map_columns_to_level_three_and_demote_prose_like_titles() {
        var result = normalize(
                new TextbookTreeBuilder.Block(2, "第一单元", ""),
                new TextbookTreeBuilder.Block(2, "1 春", ""),
                new TextbookTreeBuilder.Block(2, "思考·探究·积累", ""),
                new TextbookTreeBuilder.Block(2, "二以《那一次，我真 》为题写一篇作文。", ""),
                new TextbookTreeBuilder.Block(2, "第二单元", ""));

        assertThat(result.blocks()).filteredOn(block -> block.level() == 3)
                .extracting(TextbookTreeBuilder.Block::title)
                .containsExactly("思考·探究·积累");
        assertThat(result.blocks()).filteredOn(block -> block.level() == 0)
                .extracting(TextbookTreeBuilder.Block::text)
                .containsExactly("二以《那一次，我真 》为题写一篇作文。");
        assertThat(result.report().demotedToBody()).isEqualTo(1);
    }

    @Test
    void should_keep_original_levels_when_document_has_no_units() {
        var result = normalize(
                new TextbookTreeBuilder.Block(1, "Chapter One Addition", ""),
                new TextbookTreeBuilder.Block(0, null, "1 + 1 = 2"),
                new TextbookTreeBuilder.Block(1, "Chapter Two Division", ""));

        assertThat(result.blocks()).extracting(TextbookTreeBuilder.Block::title)
                .containsExactly("Chapter One Addition", null, "Chapter Two Division");
        assertThat(result.report().warnings())
                .anyMatch(warning -> warning.contains("沿用文件自带的标题层级"));
    }

    @Test
    void should_strip_mineru_superscript_and_join_letter_spaced_words() {
        var result = normalize(
                new TextbookTreeBuilder.Block(2, "第一单元", ""),
                new TextbookTreeBuilder.Block(2, "1 春<sup>a</sup>", ""),
                new TextbookTreeBuilder.Block(2, "义 务 教 育 教 科 书", ""),
                new TextbookTreeBuilder.Block(2, "第二单元", ""),
                new TextbookTreeBuilder.Block(2, "2 济南的冬天", ""));

        assertThat(result.blocks()).filteredOn(block -> block.level() == 2)
                .extracting(TextbookTreeBuilder.Block::title)
                .containsExactly("1 春", "义务教育教科书", "2 济南的冬天");
    }

    @Test
    void should_keep_pages_on_surrounding_blocks() {
        var result = normalize(
                new TextbookTreeBuilder.Block(2, "第一单元", "", 7),
                new TextbookTreeBuilder.Block(0, null, "正文", 8),
                new TextbookTreeBuilder.Block(2, "第二单元", "", 30));

        assertThat(result.blocks()).extracting(TextbookTreeBuilder.Block::page)
                .containsExactly(7, 8, 30);
    }
}
