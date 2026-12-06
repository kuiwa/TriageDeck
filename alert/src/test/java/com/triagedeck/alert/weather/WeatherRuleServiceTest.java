package com.triagedeck.alert.weather;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.nio.charset.StandardCharsets;

import org.junit.jupiter.api.Test;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.core.io.ResourceLoader;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.triagedeck.alert.domain.Severity;

class WeatherRuleServiceTest {

    private final ObjectMapper objectMapper = new ObjectMapper();

    @Test
    void should_classify_temperature_and_precipitation_with_inclusive_thresholds() throws Exception {
        WeatherRuleService service = service("""
                {
                  "temperatureC": {"LOW": 30, "MEDIUM": 35, "HIGH": 38, "CRITICAL": 40},
                  "precipitationMm": {"LOW": 1, "MEDIUM": 5, "HIGH": 10, "CRITICAL": 20}
                }
                """);

        JsonNode payload = objectMapper.readTree("{\"temperatureC\":38,\"precipitation\":2}");
        assertThat(service.evaluate(payload).severity()).isEqualTo(Severity.HIGH);

        payload = objectMapper.readTree("{\"temperatureC\":28,\"precipitation\":20}");
        assertThat(service.evaluate(payload).severity()).isEqualTo(Severity.CRITICAL);
    }

    @Test
    void should_use_info_when_no_threshold_is_met() throws Exception {
        WeatherRuleService service = service("""
                {"temperatureC": {}, "precipitationMm": {}}
                """);

        WeatherRuleService.Evaluation evaluation = service.evaluate(
                objectMapper.readTree("{\"temperatureC\":22,\"precipitation\":0}"));

        assertThat(evaluation.severity()).isEqualTo(Severity.INFO);
        assertThat(evaluation.hasMeasurement()).isTrue();
    }

    @Test
    void should_reject_non_monotonic_thresholds() {
        assertThatThrownBy(() -> service("""
                {"temperatureC": {"LOW": 35, "HIGH": 30}, "precipitationMm": {}}
                """))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("单调递增");
    }

    @Test
    void should_reject_non_numeric_observation_metric() throws Exception {
        WeatherRuleService service = service("""
                {"temperatureC": {}, "precipitationMm": {}}
                """);

        assertThatThrownBy(() -> service.evaluate(objectMapper.readTree(
                "{\"temperatureC\":\"not-a-number\",\"precipitation\":0}")))
                .isInstanceOf(WeatherRuleService.InvalidWeatherMetricException.class);
    }

    private WeatherRuleService service(String json) {
        ResourceLoader resourceLoader = mock(ResourceLoader.class);
        when(resourceLoader.getResource("test:weather-rules"))
                .thenReturn(new ByteArrayResource(json.getBytes(StandardCharsets.UTF_8)));
        WeatherProperties properties = new WeatherProperties();
        properties.setRulesFile("test:weather-rules");
        return new WeatherRuleService(objectMapper, resourceLoader, properties);
    }
}
