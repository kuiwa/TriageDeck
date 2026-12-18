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
    void should_extract_complete_questions_from_rich_layout_sample() {
        String raw = "<｜ref｜>title<｜/ref｜><｜box｜>[[171,176,327,197]]<｜/box｜> 第一部分 题册\n"
                + "<｜ref｜>title<｜/ref｜><｜box｜>[[171,248,367,266]]<｜/box｜> 一、基础知识（第1—4题）\n"
                + "<｜ref｜>text<｜/ref｜><｜box｜>[[171,273,451,293]]<｜/box｜> 1. 下列加点字注音有误的一项是 ( )\n"
                + "<｜ref｜>list<｜/ref｜><｜box｜>[[194,298,567,395]]<｜/box｜>\n"
                + "<｜ref｜>text<｜/ref｜><｜box｜>[[194,298,567,321]]<｜/box｜> A. 着落（zhuó） 一霎（shà） 人声鼎沸（dǐng）\n"
                + "<｜ref｜>text<｜/ref｜><｜box｜>[[195,323,509,342]]<｜/box｜> B. 贮蓄（zhù） 雕镂（lòu） 翻来覆去（fù）\n"
                + "<｜ref｜>text<｜/ref｜><｜box｜>[[195,344,529,368]]<｜/box｜> C. 粗犷 (guǎng) 匿笑 (nì) 咄咄逼人 (duō)\n"
                + "<｜ref｜>text<｜/ref｜><｜box｜>[[195,370,559,395]]<｜/box｜> D. 吞噬（shì） 酝酿（liàng） 呼朋引伴（yǐn）\n"
                + "<｜ref｜>text<｜/ref｜><｜box｜>[[171,400,451,419]]<｜/box｜> 2. 下列语句中书写正确的一项是 (1)\n"
                + "<｜ref｜>text<｜/ref｜><｜box｜>[[194,424,704,448]]<｜/box｜> A. 但这时候，雨已经化了装。\n"
                + "<｜ref｜>text<｜/ref｜><｜box｜>[[194,450,709,470]]<｜/box｜> B. 我是红莲，心中的雨点来了。\n"
                + "<｜ref｜>text<｜/ref｜><｜box｜>[[169,525,490,545]]<｜/box｜> 3. 下列句子中加点成语使用有误的一项是 (1)\n"
                + "<｜ref｜>text<｜/ref｜><｜box｜>[[194,553,766,590]]<｜/box｜> A. 蜀绣非遗展开展伊始。\n"
                + "<｜ref｜>text<｜/ref｜><｜box｜>[[194,601,766,640]]<｜/box｜> B. 运动会的项目分配合理。\n"
                + "<｜ref｜>text<｜/ref｜><｜box｜>[[164,751,404,770]]<｜/box｜> 4. 下列语句中没有语病的一项是\n"
                + "<｜ref｜>text<｜/ref｜><｜box｜>[[194,777,743,799]]<｜/box｜> A. 川剧传承和发展能否焕发新的活力。\n"
                + "<｜ref｜>text<｜/ref｜><｜box｜>[[194,803,743,825]]<｜/box｜> B. 通过建川博物馆研学活动。\n"
                + "<｜ref｜>text<｜/ref｜><｜box｜>[[194,832,743,854]]<｜/box｜> C. 成都的秋天银杏染黄街巷。";

        var parsed = OcrMarkupParser.parse(raw);
        var grouped = QuestionBlockGrouper.group(parsed.blocks());

        assertThat(grouped).hasSize(4);
        assertThat(grouped.get(0).text()).contains("1. 下列加点字注音有误的一项是")
                .contains("A. 着落").contains("B. 贮蓄").contains("C. 粗犷").contains("D. 吞噬");
        assertThat(grouped.get(0).text()).contains("\nA. 着落");
        assertThat(grouped.get(1).text()).contains("A. 但这时候").contains("B. 我是红莲");
        assertThat(grouped.get(2).text()).contains("A. 蜀绣").contains("B. 运动会");
        assertThat(grouped.get(3).text()).contains("A. 川剧").contains("B. 通过").contains("C. 成都");
        assertThat(grouped).allMatch(block -> !block.text().contains("第一部分 题册"));
    }

    @Test
    void should_return_empty_for_blank_blocks() {
        assertThat(QuestionBlockGrouper.group(List.of())).isEmpty();
        assertThat(QuestionBlockGrouper.group(List.of(block("  ", 0, 0, 0, 0)))).isEmpty();
    }


    @Test
    void should_split_listening_questions_with_handwritten_letter_prefix() {
        List<OcrMarkupParser.Block> blocks = List.of(
                block("一、听句子,选择正确答语。", 0.05, 0.05, 0.90, 0.02),
                block("(A) 1. A. Let's go. B. I want it. C. That's all.", 0.05, 0.10, 0.90, 0.02),
                block("(B) 2. A. Yes, I am. B. Sure. C. You're right.", 0.05, 0.12, 0.90, 0.02),
                block("(C) 3. A. Have fun. B. I think so. C. She is friendly.", 0.05, 0.14, 0.90, 0.02));

        var grouped = QuestionBlockGrouper.group(blocks);

        assertThat(grouped).hasSize(3);
        assertThat(grouped.get(0).text()).contains("1. A. Let's go.");
        assertThat(grouped.get(1).text()).contains("2. A. Yes, I am.");
        assertThat(grouped.get(2).text()).contains("3. A. Have fun.");
    }

    @Test
    void should_split_question_without_parentheses_letter_prefix() {
        List<OcrMarkupParser.Block> blocks = List.of(
                block("三、听对话,根据对话内容及问题选择正确答案。", 0.05, 0.05, 0.90, 0.02),
                block("B11. What's Sarah like?", 0.05, 0.10, 0.45, 0.02),
                block("A. She's tall.", 0.05, 0.12, 0.35, 0.02),
                block("B. She's short.", 0.46, 0.12, 0.35, 0.02),
                block("(A)12. Where is Sarah from?", 0.05, 0.14, 0.45, 0.02),
                block("A. Australia.", 0.05, 0.16, 0.30, 0.02));

        var grouped = QuestionBlockGrouper.group(blocks);

        assertThat(grouped).hasSize(2);
        assertThat(grouped.get(0).text()).contains("B11. What's Sarah like?")
                .contains("A. She's tall.").contains("B. She's short.");
        assertThat(grouped.get(1).text()).contains("(A)12. Where is Sarah from?");
    }

    @Test
    void should_keep_table_html_inside_question() {
        List<OcrMarkupParser.Block> blocks = List.of(
                block("四、听短文,完成图表。", 0.05, 0.05, 0.90, 0.02),
                block("(21) The two friends", 0.05, 0.10, 0.90, 0.02),
                block("<table><tr><td>Name</td><td>Age</td></tr></table>", 0.05, 0.20, 0.90, 0.10),
                block("(22) Age", 0.05, 0.40, 0.90, 0.02));

        var grouped = QuestionBlockGrouper.group(blocks);

        assertThat(grouped).hasSize(2);
        assertThat(grouped.get(0).text()).contains("(21) The two friends").contains("<table>");
        assertThat(grouped.get(1).text()).contains("(22) Age");
    }

    private static OcrMarkupParser.Block block(String text, double x, double y, double w, double h) {
        return new OcrMarkupParser.Block(text, x, y, w, h);
    }
}
