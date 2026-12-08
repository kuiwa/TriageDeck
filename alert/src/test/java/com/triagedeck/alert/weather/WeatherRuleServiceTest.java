package com.triagedeck.alert.weather;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.core.io.DefaultResourceLoader;
import org.springframework.core.io.ResourceLoader;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.triagedeck.alert.domain.Severity;

class WeatherRuleServiceTest {

    private final ObjectMapper objectMapper = new ObjectMapper();

    @TempDir
    Path tempDir;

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

    @Test
    void should_materialize_default_rules_when_file_is_missing() throws Exception {
        Path rulesFile = tempDir.resolve("weather").resolve("weather-alert-rules.json");
        Files.createDirectories(rulesFile.getParent());

        WeatherRuleService service = serviceAt("file:" + rulesFile);

        assertThat(rulesFile).isRegularFile();
        assertThat(objectMapper.readTree(rulesFile.toFile()).path("temperatureC").path("CRITICAL").asDouble())
                .isEqualTo(40.0);
        assertThat(service.thresholdsJson().path("precipitationMm").path("LOW").asDouble()).isEqualTo(5.0);
    }

    @Test
    void should_fall_back_to_defaults_when_path_is_a_directory() throws Exception {
        Path rulesPath = tempDir.resolve("weather-alert-rules.json");
        Files.createDirectories(rulesPath);

        WeatherRuleService service = serviceAt("file:" + rulesPath);

        assertThat(service.thresholdsJson().path("temperatureC").path("HIGH").asDouble()).isEqualTo(38.0);
    }

    @Test
    void should_reject_file_whose_top_level_is_not_an_object() throws Exception {
        Path rulesFile = tempDir.resolve("weather-alert-rules.json");
        Files.writeString(rulesFile, "[]");

        assertThatThrownBy(() -> serviceAt("file:" + rulesFile))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("顶层必须是对象");
    }

    @Test
    void should_persist_threshold_updates_to_file() throws Exception {
        Path rulesFile = tempDir.resolve("weather-alert-rules.json");
        Files.writeString(rulesFile, """
                {"temperatureC": {}, "precipitationMm": {}}
                """);
        WeatherRuleService service = serviceAt("file:" + rulesFile);

        service.updateThresholds(objectMapper.readTree("""
                {"temperatureC": {"HIGH": 33}, "precipitationMm": {}}
                """));

        // 保存后升级为 v2 结构
        assertThat(objectMapper.readTree(rulesFile.toFile())
                .path("defaults").path("temperature").path("high").path("HIGH").asDouble())
                .isEqualTo(33.0);
    }

    @Test
    void should_support_low_and_high_temperature_bands_with_negative_values() throws Exception {
        WeatherRuleService service = service("""
                {
                  "version": 2,
                  "defaults": {
                    "temperature": {
                      "high": {"LOW": 30, "CRITICAL": 38},
                      "low": {"LOW": 10, "MEDIUM": 5, "HIGH": 0, "CRITICAL": -5}
                    },
                    "precipitation": {"high": {}}
                  },
                  "cities": {}
                }
                """);

        assertThat(service.evaluate(objectMapper.readTree("{\"temperatureC\":39}")).severity())
                .isEqualTo(Severity.CRITICAL);
        assertThat(service.evaluate(objectMapper.readTree("{\"temperatureC\":3}")).severity())
                .isEqualTo(Severity.MEDIUM);
        assertThat(service.evaluate(objectMapper.readTree("{\"temperatureC\":-8}")).severity())
                .isEqualTo(Severity.CRITICAL);
        assertThat(service.evaluate(objectMapper.readTree("{\"temperatureC\":20}")).severity())
                .isEqualTo(Severity.INFO);
    }

    @Test
    void should_reject_non_monotonic_low_band() {
        assertThatThrownBy(() -> service("""
                {
                  "version": 2,
                  "defaults": {
                    "temperature": {"high": {}, "low": {"LOW": 5, "CRITICAL": 10}},
                    "precipitation": {"high": {}}
                  },
                  "cities": {}
                }
                """))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("单调递减");
    }

    @Test
    void should_apply_city_override_to_effective_thresholds() throws Exception {
        WeatherRuleService service = service("""
                {
                  "version": 2,
                  "defaults": {
                    "temperature": {"high": {"HIGH": 38}, "low": {}},
                    "precipitation": {"high": {}}
                  },
                  "cities": {"chengdu": {"temperature": {"high": {"HIGH": 30}}}}
                }
                """);

        JsonNode payload = objectMapper.readTree("{\"temperatureC\":35}");
        assertThat(service.evaluate(payload, "chengdu").severity()).isEqualTo(Severity.HIGH);
        assertThat(service.evaluate(payload, "beijing").severity()).isEqualTo(Severity.INFO);
        assertThat(service.documentJson().path("cities").path("chengdu")
                .path("temperature").path("high").path("HIGH").asDouble()).isEqualTo(30.0);
    }

    private WeatherRuleService serviceAt(String location) {
        WeatherProperties properties = new WeatherProperties();
        properties.setRulesFile(location);
        return new WeatherRuleService(objectMapper, new DefaultResourceLoader(), properties);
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
