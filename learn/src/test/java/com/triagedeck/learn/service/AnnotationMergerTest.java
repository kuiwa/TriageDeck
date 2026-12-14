package com.triagedeck.learn.service;

import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class AnnotationMergerTest {

    @Test
    void should_drop_model_box_without_red_when_page_has_red() {
        var modelItem = item(0.1, 0.1, 0.2, 0.2, "模型框", "1+1", 0.9);
        var red = new RedInkDetector.Result(List.of(new RedInkDetector.Box(0.6, 0.6, 0.1, 0.1)));

        var merged = AnnotationMerger.merge(List.of(modelItem), Optional.of(red),
                DeepSeekOcrClient.Result.EMPTY);

        assertThat(merged).hasSize(1);
        assertThat(merged.get(0).label()).contains("红迹");
        assertThat(merged.get(0).confidence()).isEqualTo(AnnotationMerger.RED_CONFIDENCE);
    }

    @Test
    void should_keep_model_box_covered_by_red() {
        var modelItem = item(0.1, 0.1, 0.3, 0.3, "模型框", "", 0.9);
        var red = new RedInkDetector.Result(List.of(new RedInkDetector.Box(0.15, 0.15, 0.05, 0.05)));

        var merged = AnnotationMerger.merge(List.of(modelItem), Optional.of(red),
                DeepSeekOcrClient.Result.EMPTY);

        assertThat(merged).hasSize(1);
        assertThat(merged.get(0).label()).isEqualTo("模型框");
    }

    @Test
    void should_keep_model_boxes_when_page_has_no_red() {
        var modelItem = item(0.1, 0.1, 0.2, 0.2, "模型框", "", 0.9);
        var red = new RedInkDetector.Result(List.of());

        var merged = AnnotationMerger.merge(List.of(modelItem), Optional.of(red),
                DeepSeekOcrClient.Result.EMPTY);

        assertThat(merged).hasSize(1).extracting(ModelAnnotationParser.Item::label).containsExactly("模型框");
    }

    @Test
    void should_keep_model_boxes_when_red_detection_unavailable() {
        var modelItem = item(0.1, 0.1, 0.2, 0.2, "模型框", "", 0.9);

        var merged = AnnotationMerger.merge(List.of(modelItem), Optional.empty(),
                DeepSeekOcrClient.Result.EMPTY);

        assertThat(merged).hasSize(1);
    }

    @Test
    void should_override_stem_with_ocr_text_inside_box() {
        var modelItem = item(0.1, 0.1, 0.4, 0.3, "模型框", "模型抄错", 0.9);
        var ocr = new DeepSeekOcrClient.Result(List.of(
                new OcrMarkupParser.Block("3.5 × 4 = 14", 0.12, 0.15, 0.2, 0.05)), "3.5 × 4 = 14");

        var merged = AnnotationMerger.merge(List.of(modelItem), Optional.empty(), ocr);

        assertThat(merged).hasSize(1);
        assertThat(merged.get(0).stem()).isEqualTo("3.5 × 4 = 14");
    }

    @Test
    void should_fill_red_candidate_stem_from_ocr() {
        var red = new RedInkDetector.Result(List.of(new RedInkDetector.Box(0.5, 0.5, 0.1, 0.1)));
        var ocr = new DeepSeekOcrClient.Result(List.of(
                new OcrMarkupParser.Block("第3题", 0.51, 0.51, 0.08, 0.04)), "第3题");

        var merged = AnnotationMerger.merge(List.of(), Optional.of(red), ocr);

        assertThat(merged).hasSize(1);
        assertThat(merged.get(0).stem()).isEqualTo("第3题");
        assertThat(merged.get(0).errorType()).isEqualTo("其他");
        assertThat(merged.get(0).questionType()).isEqualTo("未分类");
    }

    private static ModelAnnotationParser.Item item(double x, double y, double w, double h,
                                                   String label, String stem, double confidence) {
        return new ModelAnnotationParser.Item(x, y, w, h, label, "计算错误", "计算", stem, confidence);
    }

    @Test
    void should_shift_box_down_when_ocr_text_is_lower_than_box_top() {
        var modelItem = item(0.1, 0.1, 0.4, 0.2, "模型框", "", 0.9);
        var ocr = new DeepSeekOcrClient.Result(List.of(
                new OcrMarkupParser.Block("第3题 计算", 0.12, 0.25, 0.3, 0.04),
                new OcrMarkupParser.Block("作答区", 0.12, 0.31, 0.3, 0.04)), "");

        var merged = AnnotationMerger.merge(List.of(modelItem), Optional.empty(), ocr);

        assertThat(merged).hasSize(1);
        assertThat(merged.get(0).y()).isGreaterThan(0.2);
        assertThat(merged.get(0).h()).isEqualTo(0.2);
    }

    @Test
    void should_extend_box_to_include_intersecting_red_cluster() {
        var modelItem = item(0.1, 0.2, 0.3, 0.2, "模型框", "", 0.9);
        var red = new RedInkDetector.Result(List.of(new RedInkDetector.Box(0.15, 0.35, 0.05, 0.05)));

        var merged = AnnotationMerger.merge(List.of(modelItem), Optional.of(red),
                DeepSeekOcrClient.Result.EMPTY);

        assertThat(merged).hasSize(1);
        assertThat(merged.get(0).y() + merged.get(0).h()).isGreaterThanOrEqualTo(0.4);
    }

    @Test
    void should_not_shift_box_when_ocr_union_would_grow_too_much() {
        var modelItem = item(0.1, 0.1, 0.2, 0.1, "模型框", "", 0.9);
        var red = new RedInkDetector.Result(List.of(new RedInkDetector.Box(0.15, 0.19, 0.05, 0.30)));

        var merged = AnnotationMerger.merge(List.of(modelItem), Optional.of(red),
                DeepSeekOcrClient.Result.EMPTY);

        // 红迹扩展超过保护阈值时保留原框，红迹另补候选
        assertThat(merged).extracting(ModelAnnotationParser.Item::label)
                .contains("模型框");
    }
}
