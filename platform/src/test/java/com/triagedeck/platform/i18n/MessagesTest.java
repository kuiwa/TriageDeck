package com.triagedeck.platform.i18n;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Locale;

import org.junit.jupiter.api.Test;

class MessagesTest {

    @Test
    void should_return_chinese_for_zh_locale() {
        assertThat(Messages.get(Locale.SIMPLIFIED_CHINESE, "error.alertNotFound"))
                .isEqualTo("告警不存在");
    }

    @Test
    void should_return_english_for_en_locale() {
        assertThat(Messages.get(Locale.ENGLISH, "error.alertNotFound"))
                .isEqualTo("Alert not found");
    }

    @Test
    void should_fall_back_to_chinese_for_other_locales() {
        assertThat(Messages.get(Locale.FRENCH, "error.alertNotFound"))
                .isEqualTo("告警不存在");
    }

    @Test
    void should_format_placeholders() {
        assertThat(Messages.get(Locale.ENGLISH, "error.timeInvalid", "2026-11-26T14:45:00Z"))
                .contains("2026-11-26T14:45:00Z");
    }

    @Test
    void should_return_key_when_missing() {
        assertThat(Messages.get(Locale.ENGLISH, "missing.key"))
                .isEqualTo("missing.key");
    }
}
