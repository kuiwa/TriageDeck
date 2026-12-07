package com.triagedeck.alert.api;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Locale;

import org.junit.jupiter.api.Test;

class WeatherErrorMessagesTest {

    @Test
    void should_keep_chinese_message_for_zh_locale() {
        assertThat(WeatherErrorMessages.localize("降水门限不能小于 0", Locale.SIMPLIFIED_CHINESE))
                .isEqualTo("降水门限不能小于 0");
    }

    @Test
    void should_translate_fixed_message_for_en_locale() {
        assertThat(WeatherErrorMessages.localize("降水门限不能小于 0", Locale.ENGLISH))
                .isEqualTo("Precipitation thresholds must not be negative");
    }

    @Test
    void should_translate_dynamic_message_for_en_locale() {
        assertThat(WeatherErrorMessages.localize(
                "latitude 必须在 -90 到 90 之间: 90.1", Locale.ENGLISH))
                .isEqualTo("latitude must be between -90 and 90: 90.1");
    }

    @Test
    void should_translate_rule_metric_object_for_en_locale() {
        assertThat(WeatherErrorMessages.localize(
                "天气规则 precipitationMm 必须是对象", Locale.ENGLISH))
                .isEqualTo("Weather rule precipitationMm must be an object");
    }

    @Test
    void should_fall_back_to_generic_message_for_unknown_en_message() {
        assertThat(WeatherErrorMessages.localize("unknown failure", Locale.ENGLISH))
                .isEqualTo("Invalid weather configuration request");
    }
}
