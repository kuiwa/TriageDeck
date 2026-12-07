package com.triagedeck.alert.weather;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import org.junit.jupiter.api.Test;
import org.springframework.kafka.core.KafkaTemplate;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.triagedeck.platform.event.WeatherObservationMessage;

class WeatherCollectorTest {

    private final WeatherProperties properties = mock(WeatherProperties.class);
    private final WeatherConfigService configService = mock(WeatherConfigService.class);
    private final OpenMeteoAdapter adapter = mock(OpenMeteoAdapter.class);
    private final KafkaTemplate<String, String> kafkaTemplate = mock(KafkaTemplate.class);
    private final ObjectMapper objectMapper = new ObjectMapper().findAndRegisterModules();
    private final WeatherCollector collector = new WeatherCollector(
            properties, configService, adapter, kafkaTemplate, objectMapper, "weather.observation");

    @Test
    void should_report_partial_failures_when_some_cities_fail() {
        when(properties.getLocations()).thenReturn(List.of("chengdu", "beijing"));
        when(configService.effectiveLocations(anyList())).thenReturn(Set.of("chengdu", "beijing"));
        when(configService.registeredCoordinates("chengdu")).thenReturn(Optional.empty());
        when(configService.registeredCoordinates("beijing")).thenReturn(Optional.empty());
        when(properties.coordinatesOf("chengdu"))
                .thenReturn(Optional.of(new LocationCoordinates(30.5728, 104.0668)));
        when(properties.coordinatesOf("beijing"))
                .thenReturn(Optional.of(new LocationCoordinates(39.9042, 116.4074)));

        Instant now = Instant.now();
        OpenMeteoAdapter.WeatherObservation observation = new OpenMeteoAdapter.WeatherObservation(
                "chengdu", now, now, 20.0, 50, 0.0, 1, 3.0);
        when(adapter.collect(eq("chengdu"), any())).thenReturn(observation);
        when(adapter.collect(eq("beijing"), any()))
                .thenThrow(new IllegalStateException("open-meteo 返回空响应"));
        when(adapter.toMessage(any(), anyString())).thenReturn(new WeatherObservationMessage(
                "1.0", "OPEN_METEO", "chengdu", "obs:chengdu:1", now, now,
                objectMapper.createObjectNode()));

        WeatherCollector.CollectOutcome outcome = collector.collectAllNow();

        assertThat(outcome.count()).isEqualTo(2);
        assertThat(outcome.succeeded()).isEqualTo(1);
        assertThat(outcome.failures())
                .extracting(WeatherCollector.CollectFailure::location)
                .containsExactly("beijing");
        assertThat(outcome.failures().get(0).reason()).isEqualTo("open-meteo 返回空响应");
    }

    @Test
    void should_fail_city_without_any_coordinates() {
        when(properties.getLocations()).thenReturn(List.of("atlantis"));
        when(configService.effectiveLocations(anyList())).thenReturn(Set.of("atlantis"));
        when(configService.registeredCoordinates("atlantis")).thenReturn(Optional.empty());
        when(properties.coordinatesOf("atlantis")).thenReturn(Optional.empty());

        WeatherCollector.CollectOutcome outcome = collector.collectAllNow();

        assertThat(outcome.succeeded()).isZero();
        assertThat(outcome.failures().get(0).reason()).contains("未配置坐标");
        verify(adapter, never()).collect(anyString(), any());
    }

    @Test
    void should_use_registered_coordinates_before_configured_ones() {
        when(properties.getLocations()).thenReturn(List.of("shanghai"));
        when(configService.effectiveLocations(anyList())).thenReturn(Set.of("shanghai"));
        when(configService.registeredCoordinates("shanghai"))
                .thenReturn(Optional.of(new LocationCoordinates(31.2304, 121.4737)));

        Instant now = Instant.now();
        when(adapter.collect(eq("shanghai"), eq(new LocationCoordinates(31.2304, 121.4737))))
                .thenReturn(new OpenMeteoAdapter.WeatherObservation(
                        "shanghai", now, now, 25.0, 60, 0.0, 2, 4.0));
        when(adapter.toMessage(any(), anyString())).thenReturn(new WeatherObservationMessage(
                "1.0", "OPEN_METEO", "shanghai", "obs:shanghai:1", now, now,
                objectMapper.createObjectNode()));

        WeatherCollector.CollectOutcome outcome = collector.collectAllNow();

        assertThat(outcome.succeeded()).isEqualTo(1);
        verify(properties, never()).coordinatesOf("shanghai");
    }
}
