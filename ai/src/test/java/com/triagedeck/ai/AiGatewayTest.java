package com.triagedeck.ai;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.triagedeck.platform.model.ModelOption;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AiGatewayTest {

    private static AiGateway gateway(boolean enabled, boolean mock, String baseUrl, String apiKey) {
        return new AiGateway(new ObjectMapper(), enabled, mock, baseUrl, apiKey,
                "gpt-4o-mini", "", "Asia/Shanghai", Duration.ofSeconds(1));
    }

    @Test
    void should_report_vision_model_unavailable_by_default() {
        assertTrue(gateway(true, false, "http://model", "key").visionModelName().isEmpty());
    }

    @Test
    void should_not_configure_when_mock() {
        assertFalse(gateway(true, true, "http://model", "key").isConfigured());
    }

    @Test
    void should_not_configure_when_api_key_missing() {
        assertFalse(gateway(true, false, "http://model", "").isConfigured());
    }

    @Test
    void should_not_configure_when_base_url_missing() {
        assertFalse(gateway(true, false, "", "key").isConfigured());
    }

    @Test
    void should_configure_when_all_present() {
        assertTrue(gateway(true, false, "http://model", "key").isConfigured());
    }

    @Test
    void should_return_empty_filter_without_network_when_unconfigured() {
        assertTrue(gateway(true, false, "", "").toFilterJson("严重告警").isEmpty());
    }

    @Test
    void should_respect_enabled_flag() {
        assertFalse(gateway(false, false, "http://model", "key").isEnabled());
    }

    @Test
    void should_list_legacy_default_and_configured_custom_models() {
        AiProperties properties = new AiProperties();
        properties.setBaseUrl("https://api.deepseek.com");
        properties.setApiKey("deepseek-key");
        properties.setModel("deepseek-flash");
        properties.setVisionModel("deepseek-flash");
        AiProperties.ModelConfig silicon = new AiProperties.ModelConfig();
        silicon.setId("siliconflow");
        silicon.setLabel("SiliconFlow");
        silicon.setBaseUrl("https://api.siliconflow.cn/v1");
        silicon.setApiKey("silicon-key");
        silicon.setTextModel("deepseek-ai/DeepSeek-V4.1-Flash");
        silicon.setVisionModel("deepseek-ai/DeepSeek-V4.1-Flash");
        AiProperties.ModelConfig empty = new AiProperties.ModelConfig();
        empty.setId("empty");
        empty.setBaseUrl("https://example.com");
        empty.setApiKey("");
        properties.setModels(List.of(silicon, empty));

        AiGateway gateway = new AiGateway(new ObjectMapper(), properties, "Asia/Shanghai");

        List<ModelOption> options = gateway.availableModels();
        assertTrue(options.stream().map(ModelOption::id).toList().contains("default"));
        assertTrue(options.stream().map(ModelOption::id).toList().contains("siliconflow"));
        assertEquals(2, options.size());
        assertTrue(options.stream().anyMatch(o -> o.label().contains("DeepSeek")));
        assertEquals("default", gateway.defaultModelId());
        assertTrue(gateway.isConfigured("siliconflow"));
        assertFalse(gateway.isConfigured("unknown"));
        assertEquals("deepseek-ai/DeepSeek-V4.1-Flash", gateway.modelName("siliconflow"));
    }

    @Test
    void should_respect_configured_default_model_id() {
        AiProperties properties = new AiProperties();
        properties.setBaseUrl("https://api.deepseek.com");
        properties.setApiKey("deepseek-key");
        properties.setModel("deepseek-flash");
        properties.setDefaultModelId("siliconflow");
        AiProperties.ModelConfig silicon = new AiProperties.ModelConfig();
        silicon.setId("siliconflow");
        silicon.setLabel("SiliconFlow");
        silicon.setBaseUrl("https://api.siliconflow.cn/v1");
        silicon.setApiKey("silicon-key");
        silicon.setTextModel("silicon-text");
        properties.setModels(List.of(silicon));

        AiGateway gateway = new AiGateway(new ObjectMapper(), properties, "Asia/Shanghai");

        assertEquals("siliconflow", gateway.defaultModelId());
        assertEquals("silicon-text", gateway.modelName());
    }
}
