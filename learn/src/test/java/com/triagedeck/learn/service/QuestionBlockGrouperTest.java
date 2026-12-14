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
    void should_return_empty_for_blank_blocks() {
        assertThat(QuestionBlockGrouper.group(List.of())).isEmpty();
        assertThat(QuestionBlockGrouper.group(List.of(block("  ", 0, 0, 0, 0)))).isEmpty();
    }

    @Test
    void should_infer_question_type_from_text() {
        assertThat(QuestionBlockGrouper.inferQuestionType("单项选择题")).isEqualTo("选择");
        assertThat(QuestionBlockGrouper.inferQuestionType("阅读理解")).isEqualTo("阅读");
        assertThat(QuestionBlockGrouper.inferQuestionType("随便什么")).isEqualTo("未分类");
    }

    private static OcrMarkupParser.Block block(String text, double x, double y, double w, double h) {
        return new OcrMarkupParser.Block(text, x, y, w, h);
    }
}
