package com.triagedeck.learn.service;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

/** Markdown 参考文件（ADR-0046 §2.4）：只抽标题、只做集合比对，绝不参与建库。 */
class MarkdownReferenceExtractorTest {

    @Test
    void should_extract_headings_in_document_order() {
        List<String> headings = MarkdownReferenceExtractor.headings("""
                # 语文

                正文

                ## 第一单元

                ### 1 春

                ![image](https://example.com/a.jpg)
                """);

        assertThat(headings).containsExactly("语文", "第一单元", "1 春");
    }

    @Test
    void should_not_report_when_title_sets_match_ignoring_spaces_and_tags() {
        assertThat(MarkdownReferenceExtractor.compare(
                List.of("5 散文诗二首", "春<sup>a</sup>"),
                List.of("5散文诗二首", "春a"))).isEmpty();
    }

    @Test
    void should_report_titles_only_in_markdown() {
        List<String> warnings = MarkdownReferenceExtractor.compare(
                List.of("第一单元", "1 春"),
                List.of("第一单元", "1 春", "2 济南的冬天", "朱自清"));

        assertThat(warnings).hasSize(1);
        assertThat(warnings.get(0))
                .contains("只在 Markdown 出现")
                .contains("2 济南的冬天")
                .contains("朱自清")
                .doesNotContain("只在 JSON 出现");
    }

    @Test
    void should_report_titles_only_in_json() {
        List<String> warnings = MarkdownReferenceExtractor.compare(
                List.of("第一单元", "1 春", "2 济南的冬天"),
                List.of("第一单元", "1 春"));

        assertThat(warnings).hasSize(1);
        assertThat(warnings.get(0))
                .contains("只在 JSON 出现")
                .contains("2 济南的冬天");
    }

    @Test
    void should_report_duplicate_counts_once() {
        List<String> warnings = MarkdownReferenceExtractor.compare(
                List.of("1 春", "1 春"),
                List.of("1 春"));

        assertThat(warnings).hasSize(1);
        assertThat(warnings.get(0)).contains("只在 JSON 出现").contains("1 春");
    }

    @Test
    void should_warn_when_reference_has_no_headings() {
        assertThat(MarkdownReferenceExtractor.compare(List.of("第一单元"), List.of()))
                .anyMatch(warning -> warning.contains("没有标题"));
    }
}
