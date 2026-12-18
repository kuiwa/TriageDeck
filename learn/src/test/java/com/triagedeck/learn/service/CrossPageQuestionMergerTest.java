package com.triagedeck.learn.service;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class CrossPageQuestionMergerTest {

    @Test
    void should_merge_next_page_option_continuation_into_previous_question() {
        LearnAnalysisService.Candidate previous = candidate(
                "3. 下列句子中加点成语使用有误的一项是 (1)\n"
                        + "A. 蜀绣非遗展开展伊始。\n"
                        + "B. 运动会的项目分配合理。");
        LearnAnalysisService.Candidate continuation = candidate(
                "C. 在人迹罕至、海拔 5200 米的珠峰大本营。\n"
                        + "D. 持续多日的连绵阴雨结束后天边渐渐放晴。");

        List<List<LearnAnalysisService.Candidate>> merged =
                CrossPageQuestionMerger.merge(List.of(List.of(previous), List.of(continuation)));

        assertThat(merged.get(0)).hasSize(1);
        assertThat(merged.get(0).get(0).questionText())
                .contains("A. 蜀绣").contains("B. 运动会")
                .contains("C. 在人迹罕至").contains("D. 持续多日");
        assertThat(merged.get(1)).isEmpty();
    }

    @Test
    void should_not_merge_next_question_with_new_number() {
        LearnAnalysisService.Candidate previous = candidate("3. 题目\nA. 甲\nB. 乙");
        LearnAnalysisService.Candidate next = candidate("4. 新题目\nA. 丙\nB. 丁");

        List<List<LearnAnalysisService.Candidate>> merged =
                CrossPageQuestionMerger.merge(List.of(List.of(previous), List.of(next)));

        assertThat(merged.get(0)).hasSize(1);
        assertThat(merged.get(1)).hasSize(1);
        assertThat(CrossPageQuestionMerger.canMerge(previous, next)).isFalse();
    }

    @Test
    void should_not_merge_question_with_parenthesisless_letter_prefix() {
        LearnAnalysisService.Candidate previous = candidate("10. 题目\nA. 甲\nB. 乙");
        LearnAnalysisService.Candidate next = candidate("B11. What's Sarah like?\nA. She's tall.\nB. She's short.");

        assertThat(CrossPageQuestionMerger.canMerge(previous, next)).isFalse();
    }

    @Test
    void should_not_merge_when_previous_question_already_has_all_options() {
        LearnAnalysisService.Candidate previous = candidate(
                "1. 题目\nA. 甲\nB. 乙\nC. 丙\nD. 丁");
        LearnAnalysisService.Candidate next = candidate("A. 下一页新内容");

        assertThat(CrossPageQuestionMerger.canMerge(previous, next)).isFalse();
    }

    private static LearnAnalysisService.Candidate candidate(String text) {
        return new LearnAnalysisService.Candidate(0.1, 0.1, 0.8, 0.2, "题目", "",
                "选择", "CORRECT", text, text, 1.0);
    }
}
