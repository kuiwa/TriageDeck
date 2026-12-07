package com.triagedeck.alert.weather;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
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

    @Test
    void should_store_explicit_coordinates() {
        service.upsert("shanghai", 31.2304, 121.4737);

        assertThat(service.locations()).contains("shanghai");
        assertThat(service.registeredCoordinates("shanghai"))
                .contains(new LocationCoordinates(31.2304, 121.4737));
    }

    @Test
    void should_normalize_location_key() {
        service.upsert(" Shanghai ", 31.2304, 121.4737);

        assertThat(service.locations()).contains("shanghai");
        assertThat(service.registeredCoordinates("SHANGHAI")).isPresent();
    }

    @Test
    void should_reject_partial_coordinates() {
        assertThatThrownBy(() -> service.upsert("shanghai", 31.2304, null))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("latitude");
        assertThat(service.locations()).isEmpty();
    }

    @Test
    void should_reject_out_of_range_coordinates() {
        assertThatThrownBy(() -> service.upsert("shanghai", 91.0, 121.4737))
                .isInstanceOf(IllegalArgumentException.class);
        assertThat(service.locations()).isEmpty();
    }

    @Test
    void should_fallback_to_configured_locations_when_registry_empty() {
        assertThat(service.effectiveLocations(List.of("chengdu", "beijing")))
                .containsExactlyInAnyOrder("chengdu", "beijing");
    }

    @Test
    void should_prefer_registered_locations_over_configured() {
        service.upsert("shanghai");

        assertThat(service.effectiveLocations(List.of("chengdu", "beijing")))
                .containsExactly("shanghai");
    }
}
