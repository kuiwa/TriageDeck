package com.triagedeck.alert.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.Map;
import java.util.Set;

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
