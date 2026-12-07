package com.triagedeck.alert.weather;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Instant;

import org.junit.jupiter.api.Test;

class OpenMeteoAdapterTest {

    @Test
    void should_parse_minute_precision_time_as_utc_when_offset_missing() {
        assertThat(OpenMeteoAdapter.parseObservedAt("2026-12-07T09:30"))
                .isEqualTo(Instant.parse("2026-12-07T09:30:00Z"));
    }

    @Test
    void should_parse_time_with_seconds_and_offset() {
        assertThat(OpenMeteoAdapter.parseObservedAt("2026-12-07T09:30:15Z"))
                .isEqualTo(Instant.parse("2026-12-07T09:30:15Z"));
        assertThat(OpenMeteoAdapter.parseObservedAt("2026-12-07T17:30:00+08:00"))
                .isEqualTo(Instant.parse("2026-12-07T09:30:00Z"));
    }

    @Test
    void should_return_null_when_time_is_blank() {
        assertThat(OpenMeteoAdapter.parseObservedAt(null)).isNull();
        assertThat(OpenMeteoAdapter.parseObservedAt(" ")).isNull();
    }

    @Test
    void should_reject_unparseable_time() {
        assertThatThrownBy(() -> OpenMeteoAdapter.parseObservedAt("not-a-time"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("not-a-time");
    }
}
