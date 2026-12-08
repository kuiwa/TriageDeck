package com.triagedeck.alert.weather;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import com.triagedeck.alert.domain.AlertIngestCommand;
import com.triagedeck.alert.domain.AlertIngestResult;
import com.triagedeck.alert.domain.Ingress;
import com.triagedeck.alert.domain.Severity;
import com.triagedeck.alert.repo.AlertActiveRepository;
import com.triagedeck.alert.service.AlertIngestService;
import com.triagedeck.platform.kafka.ProcessedEventStore;

class WeatherKafkaConsumerServiceTest {

    private static final ZoneId BUSINESS_ZONE = ZoneId.of("Asia/Shanghai");

    private final ProcessedEventStore processedEventStore = mock(ProcessedEventStore.class);
    private final WeatherObservationRepository obsRepo = mock(WeatherObservationRepository.class);
    private final AlertActiveRepository activeRepo = mock(AlertActiveRepository.class);
    private final AlertIngestService ingestService = mock(AlertIngestService.class);
    private final ObjectMapper objectMapper = new ObjectMapper().registerModule(new JavaTimeModule());
    private final WeatherRuleService ruleService = ruleServiceWithThresholds();
    private final WeatherConfigService configService = mock(WeatherConfigService.class);
    private final WeatherKafkaConsumerService service = new WeatherKafkaConsumerService(
            processedEventStore, obsRepo, activeRepo, ingestService, ruleService, configService,
            objectMapper, BUSINESS_ZONE.getId(), "triagedeck-weather-ingest");

    @Test
    void should_skip_when_offset_already_processed() {
        when(processedEventStore.tryMark("triagedeck-weather-ingest", "weather.observation", 0, 7L))
                .thenReturn(false);

        assertThat(service.handle("weather.observation", 0, 7L, payload(todayAtNoon(), 39.5, 1.0))).isNull();

        verify(ingestService, never()).ingest(any(), any());
        verify(obsRepo, never()).insertIfAbsent(anyString(), anyString(), anyString(), any(), any(), any());
    }

    @Test
    void should_skip_when_collection_id_already_inserted() {
        when(processedEventStore.tryMark("triagedeck-weather-ingest", "weather.observation", 0, 7L))
                .thenReturn(true);
        when(obsRepo.insertIfAbsent(anyString(), anyString(), anyString(), any(), any(), any())).thenReturn(false);

        assertThat(service.handle("weather.observation", 0, 7L, payload(todayAtNoon(), 39.5, 1.0))).isNull();

        verify(ingestService, never()).ingest(any(), any());
    }

    @Test
    void should_reject_invalid_message_without_location() {
        when(processedEventStore.tryMark("triagedeck-weather-ingest", "weather.observation", 0, 8L))
                .thenReturn(true);

        assertThatThrownBy(() -> service.handle("weather.observation", 0, 8L, invalidPayloadNoLocation()))
                .isInstanceOf(WeatherKafkaConsumerService.WeatherIngestException.class);
    }

    @Test
    void should_ingest_daily_alert_at_highest_metric_severity() {
        prepareObservation(7L);
        UUID alertId = UUID.randomUUID();
        Instant observedAt = todayAtNoon();
        when(ingestService.ingest(any(AlertIngestCommand.class), any(Ingress.class)))
                .thenReturn(new AlertIngestResult(alertId, true, 1, Severity.HIGH, observedAt));
        when(activeRepo.updateWeatherDailySeverity(alertId, Severity.CRITICAL)).thenReturn(1);

        service.handle("weather.observation", 0, 7L, payload(observedAt, 39.5, 20.0));

        ArgumentCaptor<AlertIngestCommand> command = ArgumentCaptor.forClass(AlertIngestCommand.class);
        ArgumentCaptor<Ingress> ingress = ArgumentCaptor.forClass(Ingress.class);
        verify(ingestService).ingest(command.capture(), ingress.capture());
        assertThat(ingress.getValue()).isEqualTo(Ingress.KAFKA);
        assertThat(command.getValue().source()).isEqualTo("OPEN_METEO");
        assertThat(command.getValue().type()).isEqualTo("WEATHER");
        assertThat(command.getValue().resourceId()).isEqualTo("chengdu");
        assertThat(command.getValue().eventCode())
                .isEqualTo(WeatherAlertExpiryService.eventCode(LocalDate.now(BUSINESS_ZONE)));
        assertThat(command.getValue().severity()).isEqualTo(Severity.CRITICAL);
        assertThat(command.getValue().message()).contains("39.5°C", "20.0mm");

        JsonNode alertPayload = command.getValue().payload();
        assertThat(alertPayload.path("weatherDate").asText()).isEqualTo(LocalDate.now(BUSINESS_ZONE).toString());
        assertThat(alertPayload.path("severity").asText()).isEqualTo("CRITICAL");
        assertThat(alertPayload.path("severityThresholds").path("temperatureC").path("HIGH").asDouble())
                .isEqualTo(38.0);
        verify(activeRepo).updateWeatherDailySeverity(alertId, Severity.CRITICAL);
    }

    @Test
    void should_use_collected_time_as_occurred_at_when_provider_time_lags() {
        prepareObservation(12L);
        UUID alertId = UUID.randomUUID();
        Instant observedAt = todayAtNoon();
        Instant collectedAt = observedAt.plusSeconds(240);
        when(ingestService.ingest(any(AlertIngestCommand.class), any(Ingress.class)))
                .thenReturn(new AlertIngestResult(alertId, false, 4, Severity.HIGH, collectedAt));
        when(activeRepo.updateWeatherDailySeverity(alertId, Severity.HIGH)).thenReturn(1);

        service.handle("weather.observation", 0, 12L, payload(observedAt, collectedAt, 39.0, 2.0));

        ArgumentCaptor<AlertIngestCommand> command = ArgumentCaptor.forClass(AlertIngestCommand.class);
        verify(ingestService).ingest(command.capture(), any(Ingress.class));
        assertThat(command.getValue().occurredAt()).isEqualTo(collectedAt);
        JsonNode alertPayload = command.getValue().payload();
        assertThat(alertPayload.path("observedAt").asText()).isEqualTo(observedAt.toString());
        assertThat(alertPayload.path("collectedAt").asText()).isEqualTo(collectedAt.toString());
        assertThat(alertPayload.path("weatherDate").asText())
                .isEqualTo(LocalDate.now(BUSINESS_ZONE).toString());
    }

    @Test
    void should_follow_latest_severity_for_same_city_and_day() {
        prepareObservation(7L);
        prepareObservation(8L);
        UUID alertId = UUID.randomUUID();
        when(ingestService.ingest(any(AlertIngestCommand.class), any(Ingress.class)))
                .thenReturn(new AlertIngestResult(alertId, true, 1, Severity.HIGH, todayAtNoon()));
        when(activeRepo.updateWeatherDailySeverity(alertId, Severity.HIGH)).thenReturn(1);
        when(activeRepo.updateWeatherDailySeverity(alertId, Severity.INFO)).thenReturn(1);
        Instant observedAt = todayAtNoon();

        service.handle("weather.observation", 0, 7L, payload(observedAt, 39.0, 2.0));
        service.handle("weather.observation", 0, 8L, payload(observedAt.plusSeconds(60), 20.0, 0.0));

        ArgumentCaptor<AlertIngestCommand> command = ArgumentCaptor.forClass(AlertIngestCommand.class);
        org.mockito.Mockito.verify(ingestService, org.mockito.Mockito.times(2))
                .ingest(command.capture(), any(Ingress.class));
        assertThat(command.getAllValues()).extracting(AlertIngestCommand::eventCode).containsOnly(
                WeatherAlertExpiryService.eventCode(LocalDate.now(BUSINESS_ZONE)));
        assertThat(command.getAllValues()).extracting(AlertIngestCommand::severity)
                .containsExactly(Severity.HIGH, Severity.INFO);
        verify(activeRepo).updateWeatherDailySeverity(alertId, Severity.INFO);
    }

    @Test
    void should_create_info_daily_alert_when_no_threshold_is_matched() {
        prepareObservation(9L);
        UUID alertId = UUID.randomUUID();
        Instant observedAt = todayAtNoon();
        WeatherRuleService noThresholds = new WeatherRuleService(objectMapper, Map.of(), Map.of());
        WeatherKafkaConsumerService infoService = new WeatherKafkaConsumerService(
                processedEventStore, obsRepo, activeRepo, ingestService, noThresholds, configService,
                objectMapper, BUSINESS_ZONE.getId(), "triagedeck-weather-ingest");
        when(ingestService.ingest(any(AlertIngestCommand.class), any(Ingress.class)))
                .thenReturn(new AlertIngestResult(alertId, true, 1, Severity.INFO, observedAt));
        when(activeRepo.updateWeatherDailySeverity(alertId, Severity.INFO)).thenReturn(1);

        infoService.handle("weather.observation", 0, 9L, payload(observedAt, 20.0, 0.0));

        ArgumentCaptor<AlertIngestCommand> command = ArgumentCaptor.forClass(AlertIngestCommand.class);
        verify(ingestService).ingest(command.capture(), any(Ingress.class));
        assertThat(command.getValue().severity()).isEqualTo(Severity.INFO);
    }

    @Test
    void should_not_recreate_expired_daily_alert_from_late_observation() {
        prepareObservation(10L);
        Instant yesterdayAtNoon = LocalDate.now(BUSINESS_ZONE).minusDays(1)
                .atTime(12, 0).atZone(BUSINESS_ZONE).toInstant();

        service.handle("weather.observation", 0, 10L, payload(yesterdayAtNoon, 39.5, 20.0));

        verify(ingestService, never()).ingest(any(), any());
    }

    @Test
    void should_not_ingest_when_all_metrics_are_missing() {
        prepareObservation(11L);

        service.handle("weather.observation", 0, 11L, payloadWithoutMetrics(todayAtNoon()));

        verify(ingestService, never()).ingest(any(), any());
    }

    @Test
    void should_treat_low_temperature_as_critical() {
        prepareObservation(13L);
        WeatherRuleService lowRules = new WeatherRuleService(objectMapper,
                Map.of(Severity.LOW, 30.0, Severity.CRITICAL, 40.0),
                Map.of(Severity.LOW, 10.0, Severity.MEDIUM, 5.0, Severity.HIGH, 0.0, Severity.CRITICAL, -5.0),
                Map.of(Severity.LOW, 5.0, Severity.CRITICAL, 50.0));
        WeatherKafkaConsumerService lowService = new WeatherKafkaConsumerService(
                processedEventStore, obsRepo, activeRepo, ingestService, lowRules, configService,
                objectMapper, BUSINESS_ZONE.getId(), "triagedeck-weather-ingest");
        UUID alertId = UUID.randomUUID();
        Instant observedAt = todayAtNoon();
        when(ingestService.ingest(any(AlertIngestCommand.class), any(Ingress.class)))
                .thenReturn(new AlertIngestResult(alertId, true, 1, Severity.CRITICAL, observedAt));
        when(activeRepo.updateWeatherDailySeverity(alertId, Severity.CRITICAL)).thenReturn(1);

        lowService.handle("weather.observation", 0, 13L, payload(observedAt, -8.0, 0.0));

        ArgumentCaptor<AlertIngestCommand> command = ArgumentCaptor.forClass(AlertIngestCommand.class);
        verify(ingestService).ingest(command.capture(), any(Ingress.class));
        assertThat(command.getValue().severity()).isEqualTo(Severity.CRITICAL);
        assertThat(command.getValue().message()).contains("气温≤-5.0°C");
    }

    @Test
    void should_include_effective_thresholds_in_daily_message() {
        prepareObservation(14L);
        UUID alertId = UUID.randomUUID();
        Instant observedAt = todayAtNoon();
        when(ingestService.ingest(any(AlertIngestCommand.class), any(Ingress.class)))
                .thenReturn(new AlertIngestResult(alertId, false, 2, Severity.HIGH, observedAt));
        when(activeRepo.updateWeatherDailySeverity(alertId, Severity.HIGH)).thenReturn(1);

        service.handle("weather.observation", 0, 14L, payload(observedAt, 39.0, 2.0));

        ArgumentCaptor<AlertIngestCommand> command = ArgumentCaptor.forClass(AlertIngestCommand.class);
        verify(ingestService).ingest(command.capture(), any(Ingress.class));
        assertThat(command.getValue().message())
                .contains("级别 HIGH（气温≥38.0°C / 降水≥10.0mm）");
    }

    @Test
    void should_skip_daily_alert_when_city_was_removed() {
        prepareObservation(15L);
        when(configService.excludes("chengdu")).thenReturn(true);

        service.handle("weather.observation", 0, 15L, payload(todayAtNoon(), 39.5, 20.0));

        verify(ingestService, never()).ingest(any(), any());
    }

    private void prepareObservation(long offset) {
        when(processedEventStore.tryMark("triagedeck-weather-ingest", "weather.observation", 0, offset))
                .thenReturn(true);
        when(obsRepo.insertIfAbsent(anyString(), anyString(), anyString(), any(), any(), any())).thenReturn(true);
    }

    private static WeatherRuleService ruleServiceWithThresholds() {
        ObjectMapper mapper = new ObjectMapper();
        return new WeatherRuleService(mapper,
                Map.of(Severity.LOW, 35.0, Severity.MEDIUM, 36.0, Severity.HIGH, 38.0, Severity.CRITICAL, 40.0),
                Map.of(Severity.LOW, 1.0, Severity.MEDIUM, 5.0, Severity.HIGH, 10.0, Severity.CRITICAL, 20.0));
    }

    private static Instant todayAtNoon() {
        return LocalDate.now(BUSINESS_ZONE).atTime(12, 0).atZone(BUSINESS_ZONE).toInstant();
    }

    private static String payload(Instant observedAt, double temperatureC, double precipitationMm) {
        return payload(observedAt, observedAt, temperatureC, precipitationMm);
    }

    private static String payload(Instant observedAt, Instant collectedAt,
            double temperatureC, double precipitationMm) {
        return "{\"version\":\"1.0\",\"source\":\"OPEN_METEO\",\"locationKey\":\"chengdu\","
                + "\"collectionId\":\"obs:chengdu:" + collectedAt + "\","
                + "\"collectedAt\":\"" + collectedAt + "\",\"observedAt\":\"" + observedAt + "\","
                + "\"payload\":{\"temperatureC\":" + temperatureC
                + ",\"precipitation\":" + precipitationMm + "}}";
    }

    private static String payloadWithoutMetrics(Instant observedAt) {
        return "{\"version\":\"1.0\",\"source\":\"OPEN_METEO\",\"locationKey\":\"chengdu\","
                + "\"collectionId\":\"obs:chengdu:empty\",\"collectedAt\":\"" + observedAt
                + "\",\"observedAt\":\"" + observedAt + "\",\"payload\":{}}";
    }

    private static String invalidPayloadNoLocation() {
        return "{\"version\":\"1.0\",\"source\":\"OPEN_METEO\",\"locationKey\":null,"
                + "\"collectionId\":\"obs:x:invalid\",\"collectedAt\":\"2026-12-05T02:00:00Z\","
                + "\"observedAt\":\"2026-12-05T01:55:00Z\",\"payload\":{\"temperatureC\":39.5}}";
    }
}
