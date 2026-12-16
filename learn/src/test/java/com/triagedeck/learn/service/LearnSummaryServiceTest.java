package com.triagedeck.learn.service;

import java.util.List;
import java.util.UUID;

import com.triagedeck.learn.api.LearnAnnotationView;
import com.triagedeck.learn.api.LearnRetrievalCandidate;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class LearnSummaryServiceTest {

    private final LearnSummaryService service =
            new LearnSummaryService(null, null, null, null, null, null, null);

    @Test
    void should_report_no_error_when_annotations_are_empty() {
        String markdown = service.template(List.of(), List.of());
        assertThat(markdown).contains("## 错题概览").contains("未识别到错题");
        assertThat(markdown).contains("## 知识点定位").contains("教材中未覆盖");
    }

    @Test
    void should_aggregate_error_types_and_chapter_paths() {
        List<LearnAnnotationView> annotations = List.of(
                annotation("小数点位置错了", "计算错误", "第一单元 小数乘法 / 1.1 小数乘整数"),
                annotation("忘记补零", "计算错误", "第一单元 小数乘法 / 1.2 小数乘小数"));
        String markdown = service.template(annotations, List.of());

        assertThat(markdown).contains("共识别 2 处错题");
        assertThat(markdown).contains("- 计算错误：2 处");
        assertThat(markdown).contains("- 错题 1：第一单元 小数乘法 / 1.1 小数乘整数（1 处）");
        assertThat(markdown).contains("- 错题 2：第一单元 小数乘法 / 1.2 小数乘小数（1 处）");
        assertThat(markdown).contains("## 学习建议");
    }

    @Test
    void should_fall_back_to_recall_candidate_when_no_annotation_has_chapter() {
        List<LearnAnnotationView> annotations = List.of(annotation("小数乘法", "概念错误", null));
        List<LearnRetrievalCandidate> candidates = List.of(new LearnRetrievalCandidate(
                UUID.randomUUID(), "第一单元 小数乘法 / 1.3 积的近似数", 42, 43,
                null, "近似数", "近似数正文", 0.42));

        String markdown = service.template(annotations, candidates);

        assertThat(markdown).contains("- 错题 1：按相似度最接近 第一单元 小数乘法 / 1.3 积的近似数");
    }

    private static LearnAnnotationView annotation(String label, String errorType, String chapterPath) {
        return new LearnAnnotationView(UUID.randomUUID(), UUID.randomUUID(),
                0.1, 0.1, 0.2, 0.2, label, errorType, "未分类", "WRONG", "",
                chapterPath == null ? null : UUID.randomUUID(), chapterPath,
                null, null, 0.8, "MODEL", "WRONG", "");
    }
}
