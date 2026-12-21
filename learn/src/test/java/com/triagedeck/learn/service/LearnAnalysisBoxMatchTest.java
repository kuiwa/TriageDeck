package com.triagedeck.learn.service;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class LearnAnalysisBoxMatchTest {

    private static QuestionBlockGrouper.Block block(double x, double y, double w, double h, String text) {
        return new QuestionBlockGrouper.Block(x, y, w, h, text);
    }

    @Test
    void should_match_single_block_inside_box() {
        List<QuestionBlockGrouper.Block> blocks = List.of(
                block(0.1, 0.1, 0.4, 0.1, "1. 3.5×4=?"),
                block(0.1, 0.5, 0.4, 0.1, "2. 下列正确的是"));

        assertThat(LearnAnalysisService.matchingText(blocks, 0.12, 0.12, 0.3, 0.08))
                .isEqualTo("1. 3.5×4=?");
    }

    @Test
    void should_join_multiple_blocks_in_reading_order() {
        List<QuestionBlockGrouper.Block> blocks = List.of(
                block(0.1, 0.1, 0.4, 0.1, "A. 10"),
                block(0.1, 0.02, 0.4, 0.1, "1. 3.5×4=?"),
                block(0.1, 0.5, 0.4, 0.1, "2. 下一题"));

        assertThat(LearnAnalysisService.matchingText(blocks, 0.08, 0.0, 0.5, 0.25))
                .isEqualTo("A. 10\n1. 3.5×4=?");
    }

    @Test
    void should_fallback_to_largest_overlap_when_no_threshold_hit() {
        List<QuestionBlockGrouper.Block> blocks = List.of(
                block(0.1, 0.1, 0.4, 0.1, "1. 大块"));

        assertThat(LearnAnalysisService.matchingText(blocks, 0.05, 0.05, 0.1, 0.1))
                .isEqualTo("1. 大块");
    }

    @Test
    void should_carry_question_type_from_matched_block() {
        List<QuestionBlockGrouper.Block> blocks = List.of(
                new QuestionBlockGrouper.Block(0.1, 0.1, 0.4, 0.1, "1. 3.5×4=?", "选择"));

        LearnAnalysisService.Match match = LearnAnalysisService.match(blocks, 0.12, 0.12, 0.3, 0.08);

        assertThat(match.text()).isEqualTo("1. 3.5×4=?");
        assertThat(match.questionType()).isEqualTo("选择");
    }

    @Test
    void should_return_empty_when_box_misses_all_blocks() {
        List<QuestionBlockGrouper.Block> blocks = List.of(
                block(0.1, 0.1, 0.4, 0.1, "1. 大块"));

        assertThat(LearnAnalysisService.matchingText(blocks, 0.7, 0.7, 0.2, 0.2)).isEmpty();
    }
}
