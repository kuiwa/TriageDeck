package com.triagedeck.learn.service;

import com.fasterxml.jackson.databind.ObjectMapper;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class ModelAnnotationParserTest {

    private final ModelAnnotationParser parser = new ModelAnnotationParser(new ObjectMapper());

    @Test
    void should_parse_valid_items_in_page_order() throws Exception {
        var items = parser.parse("""
                {"items":[
                  {"x":0.1,"y":0.6,"w":0.3,"h":0.2,"label":"第二题","errorType":"计算错误","stem":"1+1","confidence":0.9},
                  {"x":0.1,"y":0.1,"w":0.4,"h":0.2,"label":"第一题","errorType":"概念错误","stem":"2+2","confidence":0.8}
                ]}
                """);

        assertThat(items).extracting(ModelAnnotationParser.Item::label)
                .containsExactly("第一题", "第二题");
        assertThat(items.get(0).stem()).isEqualTo("2+2");
        assertThat(items.get(0).errorType()).isEqualTo("概念错误");
        assertThat(items.get(0).confidence()).isEqualTo(0.8);
    }

    @Test
    void should_drop_low_confidence_items() throws Exception {
        var items = parser.parse("""
                {"items":[
                  {"x":0.1,"y":0.1,"w":0.3,"h":0.2,"label":"没把握","confidence":0.4},
                  {"x":0.1,"y":0.5,"w":0.3,"h":0.2,"label":"有把握","confidence":0.8}
                ]}
                """);

        assertThat(items).extracting(ModelAnnotationParser.Item::label).containsExactly("有把握");
    }

    @Test
    void should_keep_missing_or_zero_confidence_with_default() throws Exception {
        var items = parser.parse("""
                {"items":[
                  {"x":0.1,"y":0.1,"w":0.3,"h":0.2,"label":"未给置信度"},
                  {"x":0.1,"y":0.5,"w":0.3,"h":0.2,"label":"零置信度","confidence":0}
                ]}
                """);

        assertThat(items).hasSize(2);
        assertThat(items).allSatisfy(item ->
                assertThat(item.confidence()).isEqualTo(ModelAnnotationParser.DEFAULT_CONFIDENCE));
    }

    @Test
    void should_drop_tiny_or_out_of_bounds_boxes() throws Exception {
        var items = parser.parse("""
                {"items":[
                  {"x":0.1,"y":0.1,"w":0.005,"h":0.2,"label":"太小","confidence":0.9},
                  {"x":0.9,"y":0.1,"w":0.2,"h":0.2,"label":"越界","confidence":0.9},
                  {"x":-0.1,"y":0.1,"w":0.2,"h":0.2,"label":"负数","confidence":0.9},
                  {"x":0.1,"y":0.1,"w":0.2,"h":0.2,"label":"正常","confidence":0.9}
                ]}
                """);

        assertThat(items).extracting(ModelAnnotationParser.Item::label).containsExactly("正常");
    }

    @Test
    void should_merge_overlapping_boxes_keeping_higher_confidence() throws Exception {
        var items = parser.parse("""
                {"items":[
                  {"x":0.1,"y":0.1,"w":0.3,"h":0.3,"label":"低","confidence":0.6},
                  {"x":0.11,"y":0.11,"w":0.3,"h":0.3,"label":"高","confidence":0.9}
                ]}
                """);

        assertThat(items).hasSize(1);
        assertThat(items.get(0).label()).isEqualTo("高");
    }

    @Test
    void should_merge_nested_boxes() throws Exception {
        var items = parser.parse("""
                {"items":[
                  {"x":0.1,"y":0.1,"w":0.5,"h":0.5,"label":"整题","confidence":0.7},
                  {"x":0.2,"y":0.2,"w":0.1,"h":0.1,"label":"红叉","confidence":0.9}
                ]}
                """);

        assertThat(items).hasSize(1);
        assertThat(items.get(0).label()).isEqualTo("红叉");
    }

    @Test
    void should_strip_code_fence_and_normalize_error_type() throws Exception {
        var items = parser.parse("""
                ```json
                {"items":[{"x":0.1,"y":0.1,"w":0.3,"h":0.2,"label":"题","errorType":"粗心","confidence":0.9}]}
                ```
                """);

        assertThat(items).hasSize(1);
        assertThat(items.get(0).errorType()).isEqualTo(AnnotationErrorTypes.OTHER);
    }

    @Test
    void should_cap_items_per_image() throws Exception {
        StringBuilder json = new StringBuilder("{\"items\":[");
        for (int i = 0; i < ModelAnnotationParser.MAX_ITEMS + 5; i++) {
            if (i > 0) {
                json.append(',');
            }
            json.append("{\"x\":0.1,\"y\":0.").append(String.format("%02d", i))
                    .append(",\"w\":0.1,\"h\":0.01,\"label\":\"t").append(i)
                    .append("\",\"confidence\":0.9}");
        }
        json.append("]}");

        var items = parser.parse(json.toString());

        assertThat(items).hasSize(ModelAnnotationParser.MAX_ITEMS);
    }

    @Test
    void should_return_empty_when_items_missing_or_not_array() throws Exception {
        assertThat(parser.parse("{\"items\":null}")).isEmpty();
        assertThat(parser.parse("{\"other\":1}")).isEmpty();
    }
}
