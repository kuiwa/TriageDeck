package com.triagedeck.learn.service;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class OcrReadingOrderTest {

    @Test
    void should_read_left_column_before_right_column() {
        List<OcrMarkupParser.Block> blocks = List.of(
                block("右1", 0.55, 0.10, 0.40, 0.04),
                block("左1", 0.05, 0.10, 0.40, 0.04),
                block("右2", 0.55, 0.20, 0.40, 0.04),
                block("左2", 0.05, 0.20, 0.40, 0.04));

        List<OcrMarkupParser.Block> ordered = OcrReadingOrder.sort(blocks);

        assertThat(ordered).extracting(OcrMarkupParser.Block::text)
                .containsExactly("左1", "左2", "右1", "右2");
        assertThat(OcrReadingOrder.joinText(blocks)).isEqualTo("左1\n左2\n右1\n右2");
    }

    @Test
    void should_order_same_line_left_to_right_and_lines_top_to_bottom() {
        List<OcrMarkupParser.Block> blocks = List.of(
                block("B", 0.50, 0.100, 0.30, 0.03),
                block("A", 0.10, 0.102, 0.30, 0.03),
                block("C", 0.10, 0.200, 0.80, 0.03));

        List<OcrMarkupParser.Block> ordered = OcrReadingOrder.sort(blocks);

        assertThat(ordered).extracting(OcrMarkupParser.Block::text)
                .containsExactly("A", "B", "C");
        assertThat(OcrReadingOrder.joinText(blocks)).isEqualTo("A B\nC");
    }

    private static OcrMarkupParser.Block block(String text, double x, double y, double w, double h) {
        return new OcrMarkupParser.Block(text, x, y, w, h);
    }
}
