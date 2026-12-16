package com.triagedeck.learn.service;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;

import com.fasterxml.jackson.databind.ObjectMapper;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;

/** MinerU JSON 解析（ADR-0045 §1）：三种顶层层级、块类型与页码。 */
class ContentListTextbookParserTest {

    private final ContentListTextbookParser parser = new ContentListTextbookParser(new ObjectMapper());

    private LearnParsedDocument parse(String json) throws Exception {
        return parser.parse(new ByteArrayInputStream(json.getBytes(StandardCharsets.UTF_8)), "教材");
    }

    @Test
    void should_parse_legacy_pdf_info_shape() throws Exception {
        LearnParsedDocument parsed = parse("""
                {"pdf_info":[
                  {"page_idx":0,"para_blocks":[
                    {"type":"title","level":1,"lines":[{"spans":[{"type":"text","content":"语文"}]}]},
                    {"type":"title","level":2,"lines":[{"spans":[{"type":"text","content":"第一单元"}]}]},
                    {"type":"text","lines":[{"spans":[{"type":"text","content":"单元导语"}]}]}
                  ]},
                  {"page_idx":5,"para_blocks":[
                    {"type":"title","level":2,"lines":[{"spans":[{"type":"text","content":"1 春"}]}]}
                  ]}
                ]}
                """);

        // 解析器不做语义分层（那是 TextbookStructureNormalizer 的职责），所以「语文」仍然是标题块
        assertThat(parsed.blocks()).hasSize(4);
        assertThat(parsed.blocks().get(0).title()).isEqualTo("语文");
        assertThat(parsed.blocks().get(1).title()).isEqualTo("第一单元");
        assertThat(parsed.blocks().get(1).level()).isEqualTo(2);
        assertThat(parsed.blocks().get(2).text()).isEqualTo("单元导语");
        assertThat(parsed.blocks().get(2).page()).isEqualTo(1);
        assertThat(parsed.blocks().get(3).page()).isEqualTo(6);
    }

    @Test
    void should_parse_pages_shape_and_demote_extra_doc_titles() throws Exception {
        LearnParsedDocument parsed = parse("""
                {"pages":[{"page_idx":0,"blocks":[
                  {"type":"doc_title","content":"七年级上册"},
                  {"type":"doc_title","content":"语文"},
                  {"type":"paragraph_title","level":2,"content":"第一单元"},
                  {"type":"text","content":"正文"}
                ]}]}
                """);

        assertThat(parsed.title()).isEqualTo("七年级上册");
        assertThat(parsed.blocks()).extracting(TextbookTreeBuilder.Block::title)
                .containsExactly(null, "第一单元", null);
        assertThat(parsed.warnings()).anyMatch(warning -> warning.contains("额外的书名标题"));
    }

    @Test
    void should_drop_images_equations_and_page_noise() throws Exception {
        LearnParsedDocument parsed = parse("""
                [{"type":"header","text":"页眉"},
                 {"type":"image","text":""},
                 {"type":"equation","text":"x=1"},
                 {"type":"page_number","text":"3"},
                 {"type":"text","text":"正文"}]
                """);

        assertThat(parsed.blocks()).hasSize(1);
        assertThat(parsed.blocks().get(0).text()).isEqualTo("正文");
        assertThat(parsed.warnings())
                .anyMatch(warning -> warning.contains("图片块"))
                .anyMatch(warning -> warning.contains("公式块"))
                .anyMatch(warning -> warning.contains("页眉/页脚/页码块"));
    }

    @Test
    void should_convert_table_html_to_lines() throws Exception {
        LearnParsedDocument parsed = parse("""
                {"pdf_info":[{"page_idx":2,"para_blocks":[
                  {"type":"table","blocks":[
                    {"type":"table_caption","lines":[{"spans":[{"type":"text","content":"表1 生字"}]}]},
                    {"type":"table_body","lines":[{"spans":[{"type":"table",
                      "html":"<table><tr><td>嗡</td><td>朗</td></tr><tr><td>润</td><td>酿</td></tr></table>"}]}]}
                  ]}
                ]}]}
                """);

        String text = parsed.blocks().get(0).text();
        assertThat(text).contains("表1 生字").contains("嗡 朗").contains("润 酿");
        assertThat(text).doesNotContain("<td>");
    }

    @Test
    void should_reimport_exported_website_draft_json() throws Exception {
        LearnParsedDocument parsed = parse("""
                {"textbook":{"subject":"数学","grade":"三年级","publisher":"人教版","edition":"2024","title":"导出教材"},
                 "chapters":[{"title":"第一单元","content":"单元导语",
                   "children":[{"title":"1.1 小节","content":"小节正文"}]}]}
                """);

        assertThat(parsed.title()).isEqualTo("导出教材");
        assertThat(parsed.blocks()).extracting(TextbookTreeBuilder.Block::title)
                .containsExactly("第一单元", null, "1.1 小节", null);
        assertThat(parsed.blocks().get(0).level()).isEqualTo(1);
        assertThat(parsed.blocks().get(2).level()).isEqualTo(2);
        assertThat(parsed.blocks().get(1).text()).isEqualTo("单元导语");
        assertThat(parsed.blocks().get(3).text()).isEqualTo("小节正文");
        assertThat(parsed.warnings()).anyMatch(warning -> warning.contains("网站导出"));
    }

    @Test
    void should_reject_json_without_mineru_shapes() {
        assertThatThrownBy(() -> parse("{\"foo\":1}"))
                .isInstanceOf(ContentListTextbookParser.UnsupportedDocumentException.class)
                .hasMessageContaining("MinerU");
    }
}
