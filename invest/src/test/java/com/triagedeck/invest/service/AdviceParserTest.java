package com.triagedeck.invest.service;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

import com.fasterxml.jackson.databind.ObjectMapper;

class AdviceParserTest {

    private final AdviceParser parser = new AdviceParser(new ObjectMapper());

    @Test
    void should_parse_fenced_json_and_clamp_confidence() {
        String raw = """
                ```json
                {"action":"buy","confidence":1.8,"summary":"放量突破","reasons":["量能"],"risks":["追高"]}
                ```
                """;
        AdviceParser.Parsed parsed = parser.parse(raw);
        assertThat(parsed).isNotNull();
        assertThat(parsed.action()).isEqualTo("BUY");
        assertThat(parsed.confidence()).isEqualByComparingTo("1");
        assertThat(parsed.reasons()).containsExactly("量能");
        assertThat(parsed.disclaimer()).isNotBlank();
    }

    @Test
    void should_return_null_on_invalid_action() {
        assertThat(parser.parse("{\"action\":\"ALL_IN\",\"summary\":\"x\"}")).isNull();
        assertThat(parser.parse("not json")).isNull();
    }

    @Test
    void should_fallback_to_watch() {
        AdviceParser.Parsed fallback = parser.fallback("规则触发", "模型失败");
        assertThat(fallback.action()).isEqualTo("WATCH");
        assertThat(fallback.confidence()).isEqualByComparingTo("0");
        assertThat(fallback.summary()).isEqualTo("规则触发");
    }
}
