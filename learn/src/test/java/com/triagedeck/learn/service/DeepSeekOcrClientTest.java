package com.triagedeck.learn.service;

import java.util.List;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.triagedeck.learn.config.LearnProperties;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class DeepSeekOcrClientTest {

    @Test
    void should_reuse_ai_key_when_ai_provider_is_deepseek() {
        LearnProperties properties = new LearnProperties();
        properties.getOcr().setApiKey("");

        DeepSeekOcrClient client = new DeepSeekOcrClient(properties, new ObjectMapper(),
                "https://api.deepseek.com", "deepseek-key");

        assertThat(client.isConfigured()).isTrue();
    }

    @Test
    void should_not_reuse_key_for_other_provider() {
        LearnProperties properties = new LearnProperties();
        properties.getOcr().setApiKey("");

        DeepSeekOcrClient client = new DeepSeekOcrClient(properties, new ObjectMapper(),
                "https://api.siliconflow.cn/v1", "silicon-key");

        assertThat(client.isConfigured()).isFalse();
        assertThat(client.recognize(new byte[] { 1, 2 }, "image/jpeg", "a.jpg")).isEmpty();
    }

    @Test
    void should_prefer_explicit_ocr_key() {
        LearnProperties properties = new LearnProperties();
        properties.getOcr().setApiKey("ocr-key");

        DeepSeekOcrClient client = new DeepSeekOcrClient(properties, new ObjectMapper(),
                "https://api.siliconflow.cn/v1", "silicon-key");

        assertThat(client.isConfigured()).isTrue();
    }

    @Test
    void should_keep_raw_text_and_marker_counts_from_response() throws Exception {
        LearnProperties properties = new LearnProperties();
        properties.getOcr().setApiKey("ocr-key");
        DeepSeekOcrClient client = new DeepSeekOcrClient(properties, new ObjectMapper(),
                "https://api.deepseek.com", "key");
        String body = """
                {"pages":[{"text":"<｜ref｜>1. 计算<｜/ref｜><｜box｜>[[100,200,500,300]]<｜/box｜>\\n<｜ref｜><｜/ref｜><｜box｜>[[1,2,3,4]]<｜/box｜>"}]}
                """;

        var result = client.parseResponse(body).orElseThrow();

        assertThat(result.blocks()).hasSize(1);
        assertThat(result.rawText()).contains("1. 计算");
        assertThat(result.pageCount()).isEqualTo(1);
        assertThat(result.markerCount()).isEqualTo(2);
        assertThat(result.droppedCount()).isEqualTo(1);
    }

    @Test
    void should_be_disabled_when_config_switched_off() {
        LearnProperties properties = new LearnProperties();
        properties.getOcr().setEnabled(false);
        properties.getOcr().setApiKey("ocr-key");

        DeepSeekOcrClient client = new DeepSeekOcrClient(properties, new ObjectMapper(),
                "https://api.deepseek.com", "key");

        assertThat(client.isConfigured()).isFalse();
    }

    @Test
    void should_mark_truncated_finish_reason_as_degenerate() throws Exception {
        DeepSeekOcrClient client = newClient();
        String body = """
                {"pages":[{"text":"<｜ref｜>text<｜/ref｜><｜box｜>[[100,200,500,300]]<｜/box｜> 1. 题干","finish_reason":"length"}]}
                """;

        var result = client.parseResponse(body).orElseThrow();

        assertThat(result.degenerate()).isTrue();
    }

    @Test
    void should_mark_zero_area_repeat_loop_as_degenerate() throws Exception {
        DeepSeekOcrClient client = newClient();
        StringBuilder page = new StringBuilder();
        for (int i = 0; i < 8; i++) {
            page.append("<｜ref｜>text<｜/ref｜><｜box｜>[[87,947,589,947]]<｜/box｜> A. Her age.\\n");
        }
        String body = "{\"pages\":[{\"text\":\"" + page + "\",\"finish_reason\":\"stop\"}]}";

        var result = client.parseResponse(body).orElseThrow();

        assertThat(result.blocks()).isEmpty();
        assertThat(result.degenerate()).isTrue();
    }

    @Test
    void should_not_mark_healthy_rich_result_as_degenerate() throws Exception {
        DeepSeekOcrClient client = newClient();
        StringBuilder page = new StringBuilder();
        for (int i = 1; i <= 10; i++) {
            int y = 100 + i * 20;
            page.append("<｜ref｜>text<｜/ref｜><｜box｜>[[100,").append(y)
                    .append(",900,").append(y + 15).append("]]<｜/box｜> ").append(i)
                    .append(". 题干\\n");
        }
        String body = "{\"pages\":[{\"text\":\"" + page + "\",\"finish_reason\":\"stop\"}]}";

        var result = client.parseResponse(body).orElseThrow();

        assertThat(result.blocks()).hasSize(10);
        assertThat(result.degenerate()).isFalse();
    }

    @Test
    void should_prefer_healthy_then_fewer_dropped_then_more_blocks() {
        OcrMarkupParser.Block one = new OcrMarkupParser.Block("1. 题", 0.1, 0.1, 0.5, 0.05, "text");
        OcrMarkupParser.Block two = new OcrMarkupParser.Block("2. 题", 0.1, 0.2, 0.5, 0.05, "text");
        var healthy = new DeepSeekOcrClient.Result(List.of(one), "1", "1", 1, 5, 4, false, 1);
        var degenerate = new DeepSeekOcrClient.Result(List.of(one, two), "1", "1", 1, 10, 0,
                true, 1);
        var fewerDropped = new DeepSeekOcrClient.Result(List.of(one), "1", "1", 1, 5, 0, false, 1);
        var moreBlocks = new DeepSeekOcrClient.Result(List.of(one, two), "1", "1", 1, 5, 0,
                false, 1);

        assertThat(DeepSeekOcrClient.better(healthy, degenerate)).isTrue();
        assertThat(DeepSeekOcrClient.better(degenerate, healthy)).isFalse();
        assertThat(DeepSeekOcrClient.better(fewerDropped, healthy)).isTrue();
        assertThat(DeepSeekOcrClient.better(moreBlocks, fewerDropped)).isTrue();
    }

    private static DeepSeekOcrClient newClient() {
        LearnProperties properties = new LearnProperties();
        properties.getOcr().setApiKey("ocr-key");
        return new DeepSeekOcrClient(properties, new ObjectMapper(), "https://api.deepseek.com", "key");
    }
}
