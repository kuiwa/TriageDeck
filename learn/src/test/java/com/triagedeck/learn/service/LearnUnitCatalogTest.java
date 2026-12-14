package com.triagedeck.learn.service;

import java.util.List;

import com.triagedeck.learn.api.LearnUnitView;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class LearnUnitCatalogTest {

    @Test
    void should_read_chinese_unit_numbers_and_labels() {
        List<LearnUnitView> options = LearnUnitCatalog.options(List.of(
                "第一单元 小数乘法", "第二单元 位置与方向", "第十一单元 综合"));

        assertThat(options).extracting(LearnUnitView::unitNo).containsExactly(1, 2, 11);
        assertThat(options).extracting(LearnUnitView::label)
                .containsExactly("第一单元", "第二单元", "第十一单元");
    }

    @Test
    void should_read_english_units_and_keep_numeric_order() {
        List<LearnUnitView> options = LearnUnitCatalog.options(List.of(
                "UNIT 1 You and Me", "Starter Unit 2 Welcome", "UNIT 5 Fun Clubs"));

        assertThat(options).extracting(LearnUnitView::unitNo).containsExactly(1, 2, 5);
        assertThat(options).extracting(LearnUnitView::label)
                .containsExactly("UNIT 1", "Starter Unit 2", "UNIT 5");
    }

    @Test
    void should_fall_back_to_root_order_when_structure_unknown() {
        List<LearnUnitView> options = LearnUnitCatalog.options(List.of("前言", "附录"));

        assertThat(options).extracting(LearnUnitView::unitNo).containsExactly(1, 2);
        assertThat(options).extracting(LearnUnitView::label).containsExactly("前言", "附录");
    }

    @Test
    void should_return_empty_for_missing_titles() {
        assertThat(LearnUnitCatalog.options(List.of())).isEmpty();
        assertThat(LearnUnitCatalog.options(null)).isEmpty();
    }

    @Test
    void should_ignore_non_unit_roots_when_numbered_units_exist() {
        List<LearnUnitView> options = LearnUnitCatalog.options(List.of(
                "前言", "UNIT 1 You and Me", "UNIT 2 We're Family!", "Listening Scripts", "Grammar"));

        assertThat(options).extracting(LearnUnitView::label).containsExactly("UNIT 1", "UNIT 2");
        assertThat(options).extracting(LearnUnitView::unitNo).containsExactly(1, 2);
    }

    @Test
    void should_keep_starter_and_regular_units_without_collision() {
        List<LearnUnitView> options = LearnUnitCatalog.options(List.of(
                "前言", "Starter Unit 1 Hello!", "Starter Unit 2 Keep Tidy!",
                "UNIT 1 You and Me", "UNIT 2 We're Family!", "Appendix"));

        assertThat(options).extracting(LearnUnitView::label)
                .containsExactly("Starter Unit 1", "Starter Unit 2", "UNIT 1", "UNIT 2");
        assertThat(options).extracting(LearnUnitView::unitNo).doesNotHaveDuplicates();
    }
}
