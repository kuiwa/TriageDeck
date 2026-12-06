package com.triagedeck.alert.weather;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.Set;

import org.junit.jupiter.api.Test;

class WeatherConfigServiceTest {

    private final WeatherConfigService service = new WeatherConfigService();

    @Test
    void should_upsert_and_list_location() {
        service.upsert("shanghai", 38.0, 35.0);

        assertThat(service.locations()).contains("shanghai");
        WeatherConfigService.CityConfig cfg = service.get("shanghai");
        assertThat(cfg.location()).isEqualTo("shanghai");
        assertThat(cfg.highThreshold()).isEqualTo(38.0);
        assertThat(cfg.recoverThreshold()).isEqualTo(35.0);
    }

    @Test
    void should_use_default_thresholds_when_not_provided() {
        service.upsert("beijing", null, null);

        WeatherConfigService.CityConfig cfg = service.get("beijing");
        assertThat(cfg.highThreshold()).isEqualTo(38.0);
        assertThat(cfg.recoverThreshold()).isEqualTo(35.0);
    }

    @Test
    void should_upsert_update_existing_location() {
        service.upsert("shanghai", 38.0, 35.0);
        service.upsert("shanghai", 40.0, 36.0);

        assertThat(service.locations()).hasSize(1);
        WeatherConfigService.CityConfig cfg = service.get("shanghai");
        assertThat(cfg.highThreshold()).isEqualTo(40.0);
        assertThat(cfg.recoverThreshold()).isEqualTo(36.0);
    }

    @Test
    void should_reject_blank_location() {
        assertThatThrownBy(() -> service.upsert("   ", 38.0, 35.0))
                .isInstanceOf(IllegalArgumentException.class);
        assertThat(service.locations()).isEmpty();
    }

    @Test
    void should_return_empty_set_when_no_locations() {
        assertThat(service.locations()).isEqualTo(Set.of());
    }
}
