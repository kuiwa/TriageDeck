package com.triagedeck.learn.service;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class QuestionCandidateDeduperTest {

    private static LearnAnalysisService.Candidate candidate(double x, double y, double w, double h,
                                                            String label, String text, String status,
                                                            double confidence) {
        return new LearnAnalysisService.Candidate(x, y, w, h, label, "", "选择", status, text, text, confidence);
    }

    @Test
    void should_drop_duplicate_marks_with_same_question_number_at_adjacent_positions() {
        LearnAnalysisService.Candidate first = candidate(0.064, 0.864, 0.810, 0.024,
                "第41题答案B被红圈圈出，判为错误", "40. A. music B. help C. time 41. A. starts", "WRONG", 0.78);
        LearnAnalysisService.Candidate duplicate = candidate(0.064, 0.885, 0.787, 0.023,
                "第41题选项B被红圈圈出，判为错误", "41. A. starts B. greets C. keeps", "WRONG", 0.78);
        LearnAnalysisService.Candidate other = candidate(0.064, 0.905, 0.894, 0.026,
                "第42题括号内答案A被红笔圈出并打叉", "42. A. two B. three C. four", "WRONG", 0.82);

        List<LearnAnalysisService.Candidate> deduped =
                QuestionCandidateDeduper.dedupe(List.of(first, duplicate, other));

        assertThat(deduped).hasSize(2);
        assertThat(deduped).extracting(LearnAnalysisService.Candidate::label)
                .containsExactly("第41题选项B被红圈圈出，判为错误", "第42题括号内答案A被红笔圈出并打叉");
    }

    @Test
    void should_keep_wrong_mark_over_correct_for_same_question() {
        LearnAnalysisService.Candidate correct = candidate(0.064, 0.864, 0.81, 0.024,
                "第41题未见批改痕迹", "41. A. starts B. greets C. keeps", "CORRECT", 0.9);
        LearnAnalysisService.Candidate wrong = candidate(0.064, 0.885, 0.787, 0.023,
                "第41题答案B被红圈圈出", "41. A. starts B. greets C. keeps", "WRONG", 0.6);

        List<LearnAnalysisService.Candidate> deduped =
                QuestionCandidateDeduper.dedupe(List.of(correct, wrong));

        assertThat(deduped).hasSize(1);
        assertThat(deduped.get(0).status()).isEqualTo("WRONG");
    }

    @Test
    void should_keep_same_number_when_far_apart() {
        LearnAnalysisService.Candidate top = candidate(0.064, 0.1, 0.8, 0.02,
                "第1题答案被圈出", "1. A. one", "WRONG", 0.8);
        LearnAnalysisService.Candidate bottom = candidate(0.064, 0.8, 0.8, 0.02,
                "第1题答案被圈出", "1. A. one", "WRONG", 0.8);

        assertThat(QuestionCandidateDeduper.dedupe(List.of(top, bottom))).hasSize(2);
    }

    @Test
    void should_parse_multi_question_labels_and_fallback_to_text() {
        LearnAnalysisService.Candidate multi = candidate(0.034, 0.685, 0.9, 0.02,
                "第36、37题答案被红笔圈出并打叉", "36. A. halls", "WRONG", 0.8);
        LearnAnalysisService.Candidate noLabelNumber = candidate(0.034, 0.715, 0.9, 0.02,
                "答案被红笔划掉", "38. A. always B. never", "WRONG", 0.8);

        assertThat(QuestionCandidateDeduper.questionNumbers(multi)).containsExactly(36, 37);
        assertThat(QuestionCandidateDeduper.questionNumbers(noLabelNumber)).containsExactly(38);
    }
}
