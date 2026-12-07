package com.triagedeck.alert.api;

import static org.assertj.core.api.Assertions.assertThat;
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
import com.triagedeck.alert.domain.Severity;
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
    void should_get_weather_rules() throws Exception {
        ObjectNode expected = objectMapper.createObjectNode();
        expected.put("LOW", 30.0);
        ObjectNode temp = objectMapper.createObjectNode();
        temp.set("LOW", expected);
        ObjectNode root = objectMapper.createObjectNode();
        root.set("temperatureC", temp);
        root.set("precipitationMm", objectMapper.createObjectNode());
        when(ruleService.thresholdsJson()).thenReturn(root);

        ResponseEntity<Object> result = controller.getRules();

        assertThat(result.getStatusCode().is2xxSuccessful()).isTrue();
        assertThat(result.getBody()).isEqualTo(root);
    }

    @Test
    void should_update_weather_rules() throws Exception {
        ObjectNode input = objectMapper.createObjectNode();
        ObjectNode temp = objectMapper.createObjectNode();
        temp.put("HIGH", 39.0);
        input.set("temperatureC", temp);
        input.set("precipitationMm", objectMapper.createObjectNode());

        ObjectNode updated = objectMapper.createObjectNode();
        updated.put("HIGH", 39.0);
        ObjectNode temp2 = objectMapper.createObjectNode();
        temp2.set("HIGH", updated);
        ObjectNode root = objectMapper.createObjectNode();
        root.set("temperatureC", temp2);
        root.set("precipitationMm", objectMapper.createObjectNode());
        when(ruleService.updateThresholds(input)).thenReturn(root);

        ResponseEntity<Object> result = controller.updateRules(input);

        assertThat(result.getStatusCode().is2xxSuccessful()).isTrue();
        assertThat(result.getBody()).isEqualTo(root);
        verify(ruleService).updateThresholds(input);
    }
}
