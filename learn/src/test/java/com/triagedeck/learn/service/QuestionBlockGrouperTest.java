package com.triagedeck.learn.service;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class QuestionBlockGrouperTest {

    @Test
    void should_split_blocks_by_question_number_and_gap() {
        List<OcrMarkupParser.Block> blocks = List.of(
                block("1. 3.5×4=?", 0.1, 0.10, 0.5, 0.03),
                block("2. 计算 12×3", 0.1, 0.20, 0.5, 0.03),
                block("答：36", 0.1, 0.235, 0.3, 0.03),
                block("3. 填空", 0.1, 0.40, 0.5, 0.03));

        var grouped = QuestionBlockGrouper.group(blocks);

        assertThat(grouped).hasSize(3);
        assertThat(grouped.get(0).text()).contains("3.5×4");
        assertThat(grouped.get(1).text()).contains("12×3").contains("答：36");
        assertThat(grouped.get(2).text()).contains("填空");
    }

    @Test
    void should_skip_section_headers_and_carry_type_to_following_blocks() {
        List<OcrMarkupParser.Block> blocks = List.of(
                block("一、选择题", 0.05, 0.05, 0.2, 0.03),
                block("1. 下面哪个答案正确", 0.1, 0.15, 0.5, 0.03),
                block("A. 1  B. 2  C. 3", 0.1, 0.19, 0.5, 0.03),
                block("二、填空题", 0.05, 0.30, 0.2, 0.03),
                block("2. 3 + 5 = ____", 0.1, 0.40, 0.5, 0.03));

        var grouped = QuestionBlockGrouper.group(blocks);

        assertThat(grouped).hasSize(2);
        assertThat(grouped.get(0).text()).doesNotContain("选择题");
        assertThat(grouped.get(0).questionType()).isEqualTo("选择");
        assertThat(grouped.get(1).questionType()).isEqualTo("填空");
    }

    @Test
    void should_merge_option_lines_into_previous_question_even_with_gap() {
        List<OcrMarkupParser.Block> blocks = List.of(
                block("1. 下列哪项正确 ( )", 0.1, 0.10, 0.5, 0.03),
                block("A. 甲", 0.1, 0.30, 0.3, 0.03),
                block("B. 乙", 0.1, 0.34, 0.3, 0.03),
                block("2. 下一题", 0.1, 0.50, 0.5, 0.03));

        var grouped = QuestionBlockGrouper.group(blocks);

        assertThat(grouped).hasSize(2);
        assertThat(grouped.get(0).text()).contains("A. 甲").contains("B. 乙");
        assertThat(grouped.get(1).text()).isEqualTo("2. 下一题");
    }

    @Test
    void should_infer_type_from_structure_without_keywords() {
        assertThat(QuestionBlockGrouper.inferQuestionType("A. 苹果 B. 香蕉 C. 梨"))
                .isEqualTo("选择");
        assertThat(QuestionBlockGrouper.inferQuestionType("我的名字是____")).isEqualTo("填空");
        assertThat(QuestionBlockGrouper.inferQuestionType("3 + 4 = 7 √")).isEqualTo("其他");
        assertThat(QuestionBlockGrouper.inferQuestionType("随便什么")).isEqualTo("未分类");
    }

    @Test
    void should_report_group_stats_and_not_truncate_at_forty() {
        List<OcrMarkupParser.Block> blocks = new java.util.ArrayList<>();
        blocks.add(block("一、选择题", 0.05, 0.01, 0.2, 0.02));
        blocks.add(block("  ", 0.5, 0.5, 0.0, 0.0));
        for (int i = 1; i <= 45; i++) {
            blocks.add(block(i + ". 第 " + i + " 题", 0.1, 0.02 * i + 0.02, 0.5, 0.02));
        }

        var grouped = QuestionBlockGrouper.groupWithStats(blocks);

        assertThat(grouped.blocks()).hasSize(45);
        assertThat(grouped.stats().inputBlocks()).isEqualTo(47);
        assertThat(grouped.stats().invalidDropped()).isEqualTo(1);
        assertThat(grouped.stats().sectionHeaders()).isEqualTo(1);
        assertThat(grouped.stats().truncated()).isZero();
    }

    @Test
    void should_return_empty_for_blank_blocks() {
        assertThat(QuestionBlockGrouper.group(List.of())).isEmpty();
        assertThat(QuestionBlockGrouper.group(List.of(block("  ", 0, 0, 0, 0)))).isEmpty();
    }

    private static OcrMarkupParser.Block block(String text, double x, double y, double w, double h) {
        return new OcrMarkupParser.Block(text, x, y, w, h);
    }
}
