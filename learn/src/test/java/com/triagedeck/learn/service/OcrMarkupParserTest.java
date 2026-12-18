package com.triagedeck.learn.service;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class OcrMarkupParserTest {

    @Test
    void should_parse_blocks_and_normalize_coordinates() {
        String raw = "<｜ref｜>1. 3.5×4=14<｜/ref｜><｜box｜>[[100, 200, 600, 260]]<｜/box｜>\n"
                + "<｜ref｜>答：14<｜/ref｜><｜box｜>[[120, 300, 400, 350]]<｜/box｜>";

        OcrMarkupParser.Parsed parsed = OcrMarkupParser.parse(raw);

        assertThat(parsed.blocks()).hasSize(2);
        assertThat(parsed.blocks().get(0).text()).isEqualTo("1. 3.5×4=14");
        assertThat(parsed.blocks().get(0).x()).isEqualTo(0.1);
        assertThat(parsed.blocks().get(0).y()).isEqualTo(0.2);
        assertThat(parsed.blocks().get(0).w()).isEqualTo(0.5);
        assertThat(parsed.blocks().get(0).h()).isEqualTo(0.06);
        assertThat(parsed.plainText()).contains("1. 3.5×4=14").contains("答：14");
    }

    @Test
    void should_return_plain_text_when_no_markup() {
        OcrMarkupParser.Parsed parsed = OcrMarkupParser.parse("  只有文字，没有坐标标记  ");

        assertThat(parsed.blocks()).isEmpty();
        assertThat(parsed.plainText()).isEqualTo("只有文字，没有坐标标记");
    }

    @Test
    void should_handle_empty_input() {
        assertThat(OcrMarkupParser.parse("").plainText()).isEmpty();
        assertThat(OcrMarkupParser.parse(null).blocks()).isEmpty();
    }

    @Test
    void should_tolerate_whitespace_and_single_brackets_and_count_markers() {
        OcrMarkupParser.Parsed parsed = OcrMarkupParser.parse(
                "<｜ref｜>题一<｜/ref｜>\n<｜box｜>[100,200,300,400]<｜/box｜>\n"
                        + "<｜ref｜><｜/ref｜><｜box｜>[[500,600,700,800]]<｜/box｜>");

        assertThat(parsed.markerCount()).isEqualTo(2);
        assertThat(parsed.blocks()).hasSize(1);
        assertThat(parsed.blocks().get(0).text()).isEqualTo("题一");
        assertThat(parsed.droppedCount()).isEqualTo(1);
    }

    @Test
    void should_count_markers_even_when_no_block_matches() {
        OcrMarkupParser.Parsed parsed = OcrMarkupParser.parse(
                "<｜box｜>[[1,2,3,4]]<｜/box｜> 无 ref 文本");

        assertThat(parsed.blocks()).isEmpty();
        assertThat(parsed.markerCount()).isEqualTo(1);
        assertThat(parsed.droppedCount()).isEqualTo(1);
    }

    @Test
    void should_parse_rich_layout_and_retain_all_layout_types() {
        String raw = "<｜ref｜>title<｜/ref｜><｜box｜>[[171,176,327,197]]<｜/box｜> 第一部分 题册\n"
                + "<｜ref｜>text<｜/ref｜><｜box｜>[[171,273,451,293]]<｜/box｜> 1. 下列加点字注音有误的一项是 ( )\n"
                + "<｜ref｜>list<｜/ref｜><｜box｜>[[194,298,567,395]]<｜/box｜>\n"
                + "<｜ref｜>text<｜/ref｜><｜box｜>[[194,298,567,321]]<｜/box｜> A. 着落 (zhuó)\n"
                + "<｜ref｜>page_number<｜/ref｜><｜box｜>[[465,917,475,928]]<｜/box｜> 3";

        OcrMarkupParser.Parsed parsed = OcrMarkupParser.parse(raw);

        assertThat(parsed.markerCount()).isEqualTo(5);
        assertThat(parsed.blocks()).hasSize(5);
        assertThat(parsed.blocks().get(0).text()).isEqualTo("第一部分 题册");
        assertThat(parsed.blocks().get(0).type()).isEqualTo("title");
        assertThat(parsed.blocks().get(1).text()).isEqualTo("1. 下列加点字注音有误的一项是 ( )");
        assertThat(parsed.blocks().get(1).x()).isEqualTo(0.171);
        assertThat(parsed.blocks().get(2).type()).isEqualTo("list");
        assertThat(parsed.blocks().get(2).text()).isEmpty();
        assertThat(parsed.blocks().get(3).text()).isEqualTo("A. 着落 (zhuó)");
        assertThat(parsed.blocks().get(4).type()).isEqualTo("page_number");
        assertThat(parsed.blocks().get(4).text()).isEqualTo("3");
        assertThat(parsed.droppedCount()).isZero();
    }

    @Test
    void should_retain_empty_image_and_unknown_image_caption_blocks() {
        String raw = "<｜ref｜>image<｜/ref｜><｜box｜>[[48,355,998,424]]<｜/box｜>\n"
                + "<｜ref｜>image_caption<｜/ref｜><｜box｜>[[727,113,858,126]]<｜/box｜> 听力音频";

        OcrMarkupParser.Parsed parsed = OcrMarkupParser.parse(raw);

        assertThat(parsed.blocks()).hasSize(2);
        assertThat(parsed.blocks().get(0).type()).isEqualTo("image");
        assertThat(parsed.blocks().get(0).text()).isEmpty();
        assertThat(parsed.blocks().get(1).type()).isEqualTo("image_caption");
        assertThat(parsed.blocks().get(1).text()).isEqualTo("听力音频");
        assertThat(parsed.plainText()).contains("听力音频");
    }

    @Test
    void should_keep_list_block_with_text_for_question_options() {
        String raw = "<｜ref｜>text<｜/ref｜><｜box｜>[[100,100,900,140]]<｜/box｜> 1. 下列哪项正确 ( )\n"
                + "<｜ref｜>list<｜/ref｜><｜box｜>[[120,160,880,240]]<｜/box｜> A. 甲  B. 乙  C. 丙  D. 丁";

        OcrMarkupParser.Parsed parsed = OcrMarkupParser.parse(raw);

        assertThat(parsed.blocks()).hasSize(2);
        assertThat(parsed.blocks().get(1).text()).contains("A. 甲").contains("D. 丁");
    }

    @Test
    void should_drop_zero_area_and_consecutive_duplicate_blocks_from_truncated_output() {
        String raw = "<｜ref｜>text<｜/ref｜><｜box｜>[[48,160,345,194]]<｜/box｜> 第 1 题\n"
                + "<｜ref｜>text<｜/ref｜><｜box｜>[[48,160,345,194]]<｜/box｜> 第 1 题\n"
                + "<｜ref｜>text<｜/ref｜><｜box｜>[[368,998,662,998]]<｜/box｜> 七上(Unit 4)-第2页(共10页)";

        OcrMarkupParser.Parsed parsed = OcrMarkupParser.parse(raw);

        assertThat(parsed.blocks()).hasSize(1);
        assertThat(parsed.blocks().get(0).text()).isEqualTo("第 1 题");
        assertThat(parsed.markerCount()).isEqualTo(3);
    }

    @Test
    void should_count_zero_area_and_repeat_run_blocks() {
        String raw = "<｜ref｜>text<｜/ref｜><｜box｜>[[87,947,589,947]]<｜/box｜> A. Her age.\n"
                + "<｜ref｜>text<｜/ref｜><｜box｜>[[87,947,589,947]]<｜/box｜> A. Her age.\n"
                + "<｜ref｜>text<｜/ref｜><｜box｜>[[87,947,589,947]]<｜/box｜> A. Her age.";

        OcrMarkupParser.Parsed parsed = OcrMarkupParser.parse(raw);

        assertThat(parsed.blocks()).isEmpty();
        assertThat(parsed.zeroAreaCount()).isEqualTo(3);
        assertThat(parsed.maxRepeatRun()).isEqualTo(3);
        assertThat(parsed.droppedCount()).isEqualTo(3);
    }

    @Test
    void should_count_consecutive_duplicate_blocks() {
        String raw = "<｜ref｜>text<｜/ref｜><｜box｜>[[100,100,500,120]]<｜/box｜> 1. 题干\n"
                + "<｜ref｜>text<｜/ref｜><｜box｜>[[100,100,500,120]]<｜/box｜> 1. 题干";

        OcrMarkupParser.Parsed parsed = OcrMarkupParser.parse(raw);

        assertThat(parsed.blocks()).hasSize(1);
        assertThat(parsed.duplicateCount()).isEqualTo(1);
        assertThat(parsed.maxRepeatRun()).isEqualTo(2);
    }

    @Test
    void should_clamp_out_of_range_coordinates() {
        OcrMarkupParser.Parsed parsed = OcrMarkupParser.parse(
                "<｜ref｜>题<｜/ref｜><｜box｜>[[-10, 20, 1200, 300]]<｜/box｜>");

        assertThat(parsed.blocks()).hasSize(1);
        assertThat(parsed.blocks().get(0).x()).isZero();
        assertThat(parsed.blocks().get(0).w()).isLessThanOrEqualTo(1.0);
    }
}
