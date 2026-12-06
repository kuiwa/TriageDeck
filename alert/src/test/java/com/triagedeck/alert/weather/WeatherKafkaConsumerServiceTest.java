package com.triagedeck.alert.weather;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;

import com.triagedeck.alert.domain.AlertIngestCommand;
import com.triagedeck.alert.domain.AlertIngestResult;
import com.triagedeck.alert.domain.Ingress;
import com.triagedeck.alert.domain.AlertRow;
import com.triagedeck.alert.domain.Severity;
import com.triagedeck.alert.repo.AlertActiveRepository;
import com.triagedeck.alert.service.AlertClearService;
import com.triagedeck.alert.service.AlertIngestService;
import com.triagedeck.platform.event.WeatherObservationMessage;
import com.triagedeck.platform.kafka.ProcessedEventStore;

class WeatherKafkaConsumerServiceTest {

    private final ProcessedEventStore processedEventStore = mock(ProcessedEventStore.class);
    private final WeatherObservationRepository obsRepo = mock(WeatherObservationRepository.class);
    private final AlertActiveRepository activeRepo = mock(AlertActiveRepository.class);
    private final AlertIngestService ingestService = mock(AlertIngestService.class);
    private final AlertClearService clearService = mock(AlertClearService.class);
    private final ObjectMapper objectMapper = new ObjectMapper().registerModule(new JavaTimeModule());
    private final String consumerGroup = "triagedeck-weather-ingest";

    private final WeatherKafkaConsumerService service = new WeatherKafkaConsumerService(
            processedEventStore, obsRepo, activeRepo, ingestService, clearService, objectMapper, consumerGroup);

    @Test
    void should_skip_when_offset_already_processed() {
        when(processedEventStore.tryMark(consumerGroup, "weather.observation", 0, 7L)).thenReturn(false);

        assertThat(service.handle("weather.observation", 0, 7L, validPayload())).isNull();

        verify(ingestService, never()).ingest(any(), any());
        verify(obsRepo, never()).insertIfAbsent(anyString(), anyString(), anyString(), any(), any(), any());
    }

    @Test
    void should_skip_when_collection_id_already_inserted() {
        when(processedEventStore.tryMark(consumerGroup, "weather.observation", 0, 7L)).thenReturn(true);
        when(obsRepo.insertIfAbsent(anyString(), anyString(), anyString(), any(), any(), any())).thenReturn(false);

        assertThat(service.handle("weather.observation", 0, 7L, validPayload())).isNull();

        verify(ingestService, never()).ingest(any(), any());
    }

    @Test
    void should_reject_invalid_message_without_location() {
        when(processedEventStore.tryMark(consumerGroup, "weather.observation", 0, 8L)).thenReturn(true);

        assertThatThrownBy(() -> service.handle("weather.observation", 0, 8L, invalidPayloadNoLocation()))
                .isInstanceOf(WeatherKafkaConsumerService.WeatherIngestException.class);
        verify(ingestService, never()).ingest(any(), any());
    }
    @Test
    void should_ingest_high_temperature_alert_with_kafka_ingress() {
        when(processedEventStore.tryMark(consumerGroup, "weather.observation", 0, 7L)).thenReturn(true);
        when(obsRepo.insertIfAbsent(anyString(), anyString(), anyString(), any(), any(), any())).thenReturn(true);
        UUID alertId = UUID.randomUUID();
        when(ingestService.ingest(any(AlertIngestCommand.class), any(Ingress.class)))
                .thenReturn(new AlertIngestResult(alertId, true, 1, Severity.HIGH, Instant.now()));

        assertThat(service.handle("weather.observation", 0, 7L, highTempPayload())).isNull();

        ArgumentCaptor<AlertIngestCommand> cmd = ArgumentCaptor.forClass(AlertIngestCommand.class);
        ArgumentCaptor<Ingress> ingress = ArgumentCaptor.forClass(Ingress.class);
        verify(ingestService).ingest(cmd.capture(), ingress.capture());
        assertThat(ingress.getValue()).isEqualTo(Ingress.KAFKA);
        assertThat(cmd.getValue().source()).isEqualTo("OPEN_METEO");
        assertThat(cmd.getValue().type()).isEqualTo("WEATHER");
        assertThat(cmd.getValue().resourceId()).isEqualTo("chengdu");
        assertThat(cmd.getValue().eventCode()).isEqualTo("WEATHER_TEMP_HIGH");
        assertThat(cmd.getValue().severity()).isEqualTo(Severity.HIGH);
        assertThat(cmd.getValue().message()).contains("39.5°C");
        assertThat(cmd.getValue().occurredAt()).isEqualTo(Instant.parse("2026-12-05T01:55:00Z"));
        assertThat(cmd.getValue().payload()).isNotNull();
    }

    @Test
    void should_not_ingest_when_temperature_normal() {
        when(processedEventStore.tryMark(consumerGroup, "weather.observation", 0, 7L)).thenReturn(true);
        when(obsRepo.insertIfAbsent(anyString(), anyString(), anyString(), any(), any(), any())).thenReturn(true);

        service.handle("weather.observation", 0, 7L, normalTempPayload());

        verify(ingestService, never()).ingest(any(), any());
        verify(clearService, never()).clear(any(), any(), any());
    }

    @Test
    void should_not_ingest_when_temperature_missing() {
        when(processedEventStore.tryMark(consumerGroup, "weather.observation", 0, 8L)).thenReturn(true);
        when(obsRepo.insertIfAbsent(anyString(), anyString(), anyString(), any(), any(), any())).thenReturn(true);

        service.handle("weather.observation", 0, 8L, missingTempPayload());

        verify(ingestService, never()).ingest(any(), any());
        verify(clearService, never()).clear(any(), any(), any());
    }

    @Test
    void should_auto_clear_when_two_consecutive_observations_below_recover_threshold() {
        when(processedEventStore.tryMark(consumerGroup, "weather.observation", 0, 7L)).thenReturn(true);
        when(obsRepo.insertIfAbsent(anyString(), anyString(), anyString(), any(), any(), any())).thenReturn(true);
        when(obsRepo.findRecentPayloadsByLocation("chengdu", 2))
                .thenReturn(List.of(recoverPayload(34.0), recoverPayload(33.0)));
        UUID alertId = UUID.randomUUID();
        AlertRow row = new AlertRow(alertId, Severity.HIGH, "OPEN_METEO", "WEATHER", "chengdu",
                "WEATHER_TEMP_HIGH", "高温预警", Instant.parse("2026-12-05T01:50:00Z"),
                Instant.parse("2026-12-05T01:55:00Z"), 1, "fp");
        when(activeRepo.findByFingerprint(anyString())).thenReturn(Optional.of(row));

        service.handle("weather.observation", 0, 7L, recoverTempPayload());

        verify(clearService).clear(alertId,
                "天气自动恢复：连续两次采集温度 <= 35.0°C", "SYSTEM");
    }

    private static String validPayload() {
        return "{\"version\":\"1.0\",\"source\":\"OPEN_METEO\",\"locationKey\":\"chengdu\","
                + "\"collectionId\":\"obs:chengdu:20261205-01\",\"collectedAt\":\"2026-12-05T02:00:00Z\","
                + "\"observedAt\":\"2026-12-05T01:55:00Z\",\"payload\":{\"temperatureC\":39.5}}";
    }

    private static String invalidPayloadNoLocation() {
        return "{\"version\":\"1.0\",\"source\":\"OPEN_METEO\",\"locationKey\":null,"
                + "\"collectionId\":\"obs:x:20261205-01\",\"collectedAt\":\"2026-12-05T02:00:00Z\","
                + "\"observedAt\":\"2026-12-05T01:55:00Z\",\"payload\":{\"temperatureC\":39.5}}";
    }

    private static String highTempPayload() {
        return validPayload(); // 39.5 >= 38
    }

    private static String normalTempPayload() {
        return "{\"version\":\"1.0\",\"source\":\"OPEN_METEO\",\"locationKey\":\"chengdu\","
                + "\"collectionId\":\"obs:chengdu:20261205-02\",\"collectedAt\":\"2026-12-05T02:05:00Z\","
                + "\"observedAt\":\"2026-12-05T02:00:00Z\",\"payload\":{\"temperatureC\":30.0}}";
    }

    private static String missingTempPayload() {
        return "{\"version\":\"1.0\",\"source\":\"OPEN_METEO\",\"locationKey\":\"chengdu\","
                + "\"collectionId\":\"obs:chengdu:20261205-03\",\"collectedAt\":\"2026-12-05T02:10:00Z\","
                + "\"observedAt\":\"2026-12-05T02:05:00Z\",\"payload\":{}}";
    }

    private static String recoverTempPayload() {
        return "{\"version\":\"1.0\",\"source\":\"OPEN_METEO\",\"locationKey\":\"chengdu\","
                + "\"collectionId\":\"obs:chengdu:20261205-04\",\"collectedAt\":\"2026-12-05T02:15:00Z\","
                + "\"observedAt\":\"2026-12-05T02:10:00Z\",\"payload\":{\"temperatureC\":33.0}}";
    }

    private static String recoverPayload(double temp) {
        return "{\"temperatureC\":" + temp + "}";
    }
}

