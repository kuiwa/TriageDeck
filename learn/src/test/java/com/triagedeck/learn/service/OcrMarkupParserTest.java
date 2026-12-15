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
    void should_clamp_out_of_range_coordinates() {
        OcrMarkupParser.Parsed parsed = OcrMarkupParser.parse(
                "<｜ref｜>题<｜/ref｜><｜box｜>[[-10, 20, 1200, 300]]<｜/box｜>");

        assertThat(parsed.blocks()).hasSize(1);
        assertThat(parsed.blocks().get(0).x()).isZero();
        assertThat(parsed.blocks().get(0).w()).isLessThanOrEqualTo(1.0);
    }
}
