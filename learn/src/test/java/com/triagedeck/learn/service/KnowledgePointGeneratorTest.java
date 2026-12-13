package com.triagedeck.learn.service;

import java.util.List;

import com.triagedeck.learn.api.LearnTextbookImportRequest;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

/** 知识点生成（ADR-0045 §3）：课文与栏目各一个，单元不生成。 */
class KnowledgePointGeneratorTest {

    @Test
    void should_create_one_point_per_lesson_and_column_but_not_unit() {
        var chapters = List.of(chapter("第一单元", List.of(
                chapter("1 春", List.of()),
                chapter("思考·探究·积累", List.of()))));

        var result = KnowledgePointGenerator.apply(chapters);

        var unit = result.get(0);
        assertThat(unit.knowledgePoints()).isEmpty();
        assertThat(unit.children()).hasSize(2);
        assertThat(unit.children()).allSatisfy(child ->
                assertThat(child.knowledgePoints()).hasSize(1));
        assertThat(unit.children()).extracting(child -> child.knowledgePoints().get(0).code())
                .containsExactly("KP-1", "KP-2");
    }

    @Test
    void should_use_title_as_name_and_first_line_as_description() {
        var result = KnowledgePointGenerator.apply(List.of(chapter("第一单元", List.of(
                new LearnTextbookImportRequest.Chapter("1 春", "", "", "\n盼望着，东风来了。\n第二段",
                        List.of(), List.of())))));

        var point = result.get(0).children().get(0).knowledgePoints().get(0);
        assertThat(point.name()).isEqualTo("1 春");
        assertThat(point.description()).isEqualTo("盼望着，东风来了。");
    }

    @Test
    void should_truncate_long_description() {
        String longLine = "甲".repeat(300);
        var result = KnowledgePointGenerator.apply(List.of(chapter("第一单元", List.of(
                new LearnTextbookImportRequest.Chapter("1 春", "", "", longLine, List.of(), List.of())))));

        assertThat(result.get(0).children().get(0).knowledgePoints().get(0).description())
                .hasSize(KnowledgePointGenerator.DESCRIPTION_CHARS);
    }

    @Test
    void should_keep_manually_provided_points() {
        var point = new LearnTextbookImportRequest.KnowledgePoint("K1", "手写知识点", "说明");
        var result = KnowledgePointGenerator.apply(List.of(chapter("第一单元", List.of(
                new LearnTextbookImportRequest.Chapter("1 春", "", "", "正文",
                        List.of(), List.of(point))))));

        assertThat(result.get(0).children().get(0).knowledgePoints()).containsExactly(point);
    }

    private static LearnTextbookImportRequest.Chapter chapter(
            String title, List<LearnTextbookImportRequest.Chapter> children) {
        return new LearnTextbookImportRequest.Chapter(title, "", "", "", children, List.of());
    }
}
