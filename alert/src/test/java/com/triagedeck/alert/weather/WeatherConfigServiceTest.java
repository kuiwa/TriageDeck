package com.triagedeck.alert.weather;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.Set;

import org.junit.jupiter.api.Test;

class WeatherConfigServiceTest {

    private final WeatherConfigService service = new WeatherConfigService();

    @Test
    void should_upsert_and_list_location() {
        service.upsert("shanghai");

        assertThat(service.locations()).contains("shanghai");
    }

    @Test
    void should_upsert_update_existing_location() {
        service.upsert("shanghai");
        service.upsert("shanghai");

        assertThat(service.locations()).hasSize(1);
    }

    @Test
    void should_reject_blank_location() {
        assertThatThrownBy(() -> service.upsert("   "))
                .isInstanceOf(IllegalArgumentException.class);
        assertThat(service.locations()).isEmpty();
    }

    @Test
    void should_return_empty_set_when_no_locations() {
        assertThat(service.locations()).isEqualTo(Set.of());
    }
}
