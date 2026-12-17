package com.triagedeck.learn.service;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import com.triagedeck.learn.api.LearnChapterView;
import com.triagedeck.learn.api.LearnKnowledgePointView;
import com.triagedeck.learn.api.LearnTextbookImportRequest;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

/** 教材树的组装与还原（导出 → 修改 → 回传的前提，ADR-0039）。 */
class TextbookTreeBuilderTest {

    @Test
    void should_build_nested_tree_from_leveled_blocks() {
        List<LearnTextbookImportRequest.Chapter> chapters = TextbookTreeBuilder.build(List.of(
                new TextbookTreeBuilder.Block(1, "第一单元", "单元导入"),
                new TextbookTreeBuilder.Block(0, null, "单元正文"),
                new TextbookTreeBuilder.Block(2, "1.1 小节", ""),
                new TextbookTreeBuilder.Block(0, null, "小节正文"),
                new TextbookTreeBuilder.Block(1, "第二单元", "")));

        assertThat(chapters).hasSize(2);
        assertThat(chapters.get(0).title()).isEqualTo("第一单元");
        assertThat(chapters.get(0).content()).isEqualTo("单元正文");
        assertThat(chapters.get(0).children()).hasSize(1);
        assertThat(chapters.get(0).children().get(0).content()).isEqualTo("小节正文");
        assertThat(chapters.get(1).title()).isEqualTo("第二单元");
    }

    @Test
    void should_split_over_long_content_into_continuation_chapters() {
        String longText = "段落一\n".repeat(TextbookTreeBuilder.MAX_CONTENT_CHARS / 4 + 10);

        List<LearnTextbookImportRequest.Chapter> chapters = TextbookTreeBuilder.build(List.of(
                new TextbookTreeBuilder.Block(1, "大章节", ""),
                new TextbookTreeBuilder.Block(0, null, longText)));

        assertThat(chapters.get(0).content().length()).isLessThanOrEqualTo(TextbookTreeBuilder.MAX_CONTENT_CHARS);
        assertThat(chapters.get(0).children()).isNotEmpty();
        assertThat(chapters.get(0).children().get(0).title()).contains("续 2");
    }

    @Test
    void should_nest_flat_rows_back_to_import_shape() {
        UUID root = UUID.randomUUID();
        UUID child = UUID.randomUUID();
        List<LearnChapterView> flat = List.of(
                new LearnChapterView(root, null, 1, "第一单元", "第一单元", 16, "单元正文", "单元正文", null, null,
                        List.of(new LearnKnowledgePointView(UUID.randomUUID(), "M3-1", "小数乘法", "说明"))),
                new LearnChapterView(child, root, 1, "1.1 小节", "第一单元 / 1.1 小节", 12, "小节正文", "小节正文",
                        null, null, List.of()));

        List<LearnTextbookImportRequest.Chapter> chapters = TextbookTreeBuilder.nest(
                flat, Map.of(root, "单元正文", child, "小节正文"));

        assertThat(chapters).hasSize(1);
        assertThat(chapters.get(0).knowledgePoints()).hasSize(1);
        assertThat(chapters.get(0).knowledgePoints().get(0).code()).isEqualTo("M3-1");
        assertThat(chapters.get(0).children()).hasSize(1);
        assertThat(chapters.get(0).children().get(0).content()).isEqualTo("小节正文");
    }

    @Test
    void should_return_empty_when_document_has_no_text() {
        assertThat(TextbookTreeBuilder.build(List.of())).isEmpty();
    }
}
