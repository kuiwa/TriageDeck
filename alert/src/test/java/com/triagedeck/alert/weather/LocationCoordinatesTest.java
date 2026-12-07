package com.triagedeck.alert.weather;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;

class LocationCoordinatesTest {

    @Test
    void should_accept_valid_coordinates() {
        LocationCoordinates coords = new LocationCoordinates(30.5728, 104.0668);

        assertThat(coords.latitude()).isEqualTo(30.5728);
        assertThat(coords.longitude()).isEqualTo(104.0668);
    }

    @Test
    void should_reject_latitude_out_of_range() {
        assertThatThrownBy(() -> new LocationCoordinates(90.1, 104.0668))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("latitude");
    }

    @Test
    void should_reject_longitude_out_of_range() {
        assertThatThrownBy(() -> new LocationCoordinates(30.5728, -180.5))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("longitude");
    }
}
