package com.triagedeck.learn.service;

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
}
