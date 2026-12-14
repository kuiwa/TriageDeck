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
    void should_clamp_out_of_range_coordinates() {
        OcrMarkupParser.Parsed parsed = OcrMarkupParser.parse(
                "<｜ref｜>题<｜/ref｜><｜box｜>[[-10, 20, 1200, 300]]<｜/box｜>");

        assertThat(parsed.blocks()).hasSize(1);
        assertThat(parsed.blocks().get(0).x()).isZero();
        assertThat(parsed.blocks().get(0).w()).isLessThanOrEqualTo(1.0);
    }
}
