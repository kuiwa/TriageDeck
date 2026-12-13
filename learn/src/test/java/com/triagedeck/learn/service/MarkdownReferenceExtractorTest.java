package com.triagedeck.learn.service;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

/** Markdown 参考文件（ADR-0045 §1）：只抽标题、只做比对，绝不参与建库。 */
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
    void should_report_count_mismatch() {
        List<String> warnings = MarkdownReferenceExtractor.compare(
                List.of("第一单元", "1 春"), List.of("第一单元"));

        assertThat(warnings).anyMatch(warning -> warning.contains("两者不一致"));
    }

    @Test
    void should_report_first_text_difference() {
        List<String> warnings = MarkdownReferenceExtractor.compare(
                List.of("第一单元", "1 春"), List.of("第一单元", "2 济南的冬天"));

        assertThat(warnings).anyMatch(warning -> warning.contains("第 2 个标题不一致"));
    }

    @Test
    void should_warn_when_reference_has_no_headings() {
        assertThat(MarkdownReferenceExtractor.compare(List.of("第一单元"), List.of()))
                .anyMatch(warning -> warning.contains("没有标题"));
    }

    @Test
    void should_not_report_when_headings_match_ignoring_spaces() {
        assertThat(MarkdownReferenceExtractor.compare(
                List.of("第五单元 活动·探究"), List.of("第五单元活动·探究"))).isEmpty();
    }
}
