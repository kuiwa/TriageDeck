package com.triagedeck.alert.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.springframework.http.ResponseEntity;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.triagedeck.alert.weather.WeatherCollector;
import com.triagedeck.alert.weather.WeatherConfigService;
import com.triagedeck.alert.weather.WeatherRuleService;
import com.triagedeck.platform.trace.TraceIds;

class WeatherConfigControllerTest {

    private final WeatherConfigService configService = mock(WeatherConfigService.class);
    private final WeatherCollector collector = mock(WeatherCollector.class);
    private final WeatherRuleService ruleService = mock(WeatherRuleService.class);
    private final TraceIds traceIds = mock(TraceIds.class);
    private final ObjectMapper objectMapper = new ObjectMapper();
    private final WeatherConfigController controller =
            new WeatherConfigController(configService, collector, ruleService, traceIds);

    @Test
    void should_upsert_location_and_delegate_to_service() {
        ResponseEntity<Object> result = controller.upsertLocation(
                new WeatherConfigController.UpsertLocationRequest("shanghai"));

        assertThat(result.getStatusCode().is2xxSuccessful()).isTrue();
        verify(configService).upsert("shanghai");
    }

    @Test
    void should_collect_all_registered_locations() {
        when(collector.collectAllNow())
                .thenReturn(new WeatherCollector.CollectOutcome(2, 2, List.of()));

        ResponseEntity<Object> result = controller.collectAll();

        assertThat(result.getStatusCode().is2xxSuccessful()).isTrue();
        assertThat(result.getBody()).isEqualTo(Map.of(
                "count", 2, "succeeded", 2, "failed", 0, "failures", List.of()));
    }

    @Test
    void should_report_failed_locations() {
        when(collector.collectAllNow()).thenReturn(new WeatherCollector.CollectOutcome(
                2, 1, List.of(new WeatherCollector.CollectFailure("beijing", "open-meteo 返回空响应"))));

        ResponseEntity<Object> result = controller.collectAll();

        assertThat(result.getBody()).isEqualTo(Map.of(
                "count", 2,
                "succeeded", 1,
                "failed", 1,
                "failures", List.of(new WeatherCollector.CollectFailure("beijing", "open-meteo 返回空响应"))));
    }

    @Test
    void should_return_zero_when_no_locations_registered() {
        when(collector.collectAllNow())
                .thenReturn(new WeatherCollector.CollectOutcome(0, 0, List.of()));

        ResponseEntity<Object> result = controller.collectAll();

        assertThat(result.getStatusCode().is2xxSuccessful()).isTrue();
        assertThat(result.getBody()).isEqualTo(Map.of(
                "message", "no locations registered",
                "count", 0, "succeeded", 0, "failed", 0, "failures", List.of()));
    }

    @Test
    void should_upsert_location_with_explicit_coordinates() {
        ResponseEntity<Object> result = controller.upsertLocation(
                new WeatherConfigController.UpsertLocationRequest("shanghai", 31.2304, 121.4737));

        assertThat(result.getStatusCode().is2xxSuccessful()).isTrue();
        verify(configService).upsert("shanghai", 31.2304, 121.4737);
    }

    @Test
    void should_get_weather_rules_with_effective_city_thresholds() {
        ObjectNode document = objectMapper.createObjectNode();
        document.put("version", 2);
        document.set("defaults", objectMapper.createObjectNode());
        document.set("cities", objectMapper.createObjectNode());
        when(ruleService.documentJson()).thenReturn(document);
        when(ruleService.effectiveJson(anyCollection())).thenReturn(objectMapper.createObjectNode());

        ResponseEntity<Object> result = controller.getRules();

        assertThat(result.getStatusCode().is2xxSuccessful()).isTrue();
        assertThat(result.getBody()).isSameAs(document);
        assertThat(((ObjectNode) result.getBody()).has("effective")).isTrue();
    }

    @Test
    void should_update_weather_rules() throws Exception {
        ObjectNode input = objectMapper.createObjectNode();
        ObjectNode temp = objectMapper.createObjectNode();
        temp.put("HIGH", 39.0);
        input.set("temperatureC", temp);
        input.set("precipitationMm", objectMapper.createObjectNode());

        ObjectNode root = objectMapper.createObjectNode();
        root.put("version", 2);
        root.set("defaults", objectMapper.createObjectNode());
        root.set("cities", objectMapper.createObjectNode());
        when(ruleService.updateThresholds(input)).thenReturn(root);
        when(ruleService.effectiveJson(anyCollection())).thenReturn(objectMapper.createObjectNode());

        ResponseEntity<Object> result = controller.updateRules(input);

        assertThat(result.getStatusCode().is2xxSuccessful()).isTrue();
        assertThat(result.getBody()).isSameAs(root);
        verify(ruleService).updateThresholds(input);
    }

    @Test
    void should_list_locations_from_registry() {
        when(configService.registrations()).thenReturn(List.of(
                new WeatherConfigService.LocationRegistration("chengdu", 30.5, 104.0)));

        ResponseEntity<Object> result = controller.listLocations();

        assertThat(result.getStatusCode().is2xxSuccessful()).isTrue();
        assertThat(result.getBody()).isEqualTo(Map.of(
                "locations", List.of(new WeatherConfigService.LocationRegistration("chengdu", 30.5, 104.0)),
                "persisted", true));
    }

    @Test
    void should_remove_location_and_report_missing_city() {
        when(configService.remove("chengdu")).thenReturn(true);
        when(configService.remove("unknown")).thenReturn(false);

        ResponseEntity<Object> removed = controller.removeLocation("chengdu");
        ResponseEntity<Object> missing = controller.removeLocation("unknown");

        assertThat(removed.getStatusCode().is2xxSuccessful()).isTrue();
        assertThat(removed.getBody()).isEqualTo(Map.of("location", "chengdu", "status", "removed"));
        assertThat(missing.getStatusCode().value()).isEqualTo(404);
    }
}
