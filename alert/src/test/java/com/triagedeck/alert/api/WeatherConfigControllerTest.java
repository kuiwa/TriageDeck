package com.triagedeck.alert.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.Set;

import org.junit.jupiter.api.Test;
import org.springframework.http.ResponseEntity;

import com.triagedeck.alert.weather.WeatherCollector;
import com.triagedeck.alert.weather.WeatherConfigService;

class WeatherConfigControllerTest {

    private final WeatherConfigService configService = mock(WeatherConfigService.class);
    private final WeatherCollector collector = mock(WeatherCollector.class);
    private final WeatherConfigController controller =
            new WeatherConfigController(configService, collector, null);

    @Test
    void should_upsert_location_and_delegate_to_service() {
        ResponseEntity<Object> result = controller.upsertLocation(
                new WeatherConfigController.UpsertLocationRequest("shanghai", 38.0, 35.0));

        assertThat(result.getStatusCode().is2xxSuccessful()).isTrue();
        verify(configService).upsert("shanghai", 38.0, 35.0);
    }

    @Test
    void should_collect_all_registered_locations() {
        when(configService.locations()).thenReturn(Set.of("chengdu", "beijing"));

        ResponseEntity<Object> result = controller.collectAll();

        assertThat(result.getStatusCode().is2xxSuccessful()).isTrue();
        verify(collector, times(1)).collectAndPublish("chengdu");
        verify(collector, times(1)).collectAndPublish("beijing");
    }

    @Test
    void should_return_zero_when_no_locations_registered() {
        when(configService.locations()).thenReturn(Set.of());

        ResponseEntity<Object> result = controller.collectAll();

        assertThat(result.getStatusCode().is2xxSuccessful()).isTrue();
        verify(collector, never()).collectAndPublish(anyString());
    }
}
