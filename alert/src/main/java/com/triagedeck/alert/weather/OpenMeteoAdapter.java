package com.triagedeck.alert.weather;

import java.time.Instant;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.web.client.RestTemplateBuilder;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestTemplate;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.triagedeck.platform.event.WeatherObservationMessage;

/**
 * Open-Meteo 来源适配逻辑（ADR-0016 §1）：
 * 负责拼装供应商请求、校验响应、裁剪本系统需要的字段；不发 Kafka、不写告警 Repository。
 * 首期固定 Open-Meteo 主机与固定地点，禁止任意目标 URL。
 */
@Component
public class OpenMeteoAdapter {

    private static final Logger log = LoggerFactory.getLogger(OpenMeteoAdapter.class);
    private static final String BASE_URL = "https://api.open-meteo.com/v1/forecast";

    private static final DateTimeFormatter OFFSET_DATE_TIME = DateTimeFormatter.ISO_OFFSET_DATE_TIME;

    private final RestTemplate restTemplate;
    private final ObjectMapper objectMapper;

    public OpenMeteoAdapter(RestTemplateBuilder restTemplateBuilder, ObjectMapper objectMapper) {
        this.restTemplate = restTemplateBuilder
                .setConnectTimeout(java.time.Duration.ofSeconds(5))
                .setReadTimeout(java.time.Duration.ofSeconds(10))
                .build();
        this.objectMapper = objectMapper;
    }

    /**
     * 采集指定地点并裁剪观测字段。
     * @return 裁剪后的观测；温度缺失视为解析失败（不得被当作正常或恢复信号）
     */
    public WeatherObservation collect(String locationKey, LocationCoordinates coords) {
        if (coords == null) {
            throw new IllegalArgumentException("未配置地点坐标: " + locationKey);
        }
        Instant collectedAt = Instant.now();
        String url = BASE_URL + "?latitude=" + coords.latitude() + "&longitude=" + coords.longitude()
                + "&current=temperature_2m,relative_humidity_2m,precipitation,weather_code,wind_speed_10m"
                + "&timezone=UTC";
        String json;
        try {
            json = restTemplate.getForObject(url, String.class);
        } catch (Exception e) {
            log.error("action=openmeteo_request_failed location={} error={}", locationKey, e.getClass().getSimpleName());
            throw e;
        }
        if (json == null || json.isBlank()) {
            throw new IllegalStateException("open-meteo 返回空响应");
        }
        JsonNode root;
        try {
            root = objectMapper.readTree(json);
        } catch (Exception e) {
            log.error("action=openmeteo_parse_failed location={} error={}", locationKey, e.getClass().getSimpleName());
            throw new IllegalStateException("open-meteo 响应解析失败", e);
        }
        JsonNode current = root.path("current");
        if (current.path("temperature_2m").isMissingNode()) {
            throw new IllegalStateException("open-meteo 缺少 temperature_2m");
        }
        Instant observedAt = parseObservedAt(current.path("time").asText());
        return new WeatherObservation(
                locationKey,
                collectedAt,
                observedAt,
                current.path("temperature_2m").asDouble(),
                current.path("relative_humidity_2m").isMissingNode() ? null : current.path("relative_humidity_2m").asInt(),
                current.path("precipitation").isMissingNode() ? null : current.path("precipitation").asDouble(),
                current.path("weather_code").isMissingNode() ? null : current.path("weather_code").asInt(),
                current.path("wind_speed_10m").isMissingNode() ? null : current.path("wind_speed_10m").asDouble());
    }

    /** 封装成平台观测 envelope（collectionId 按地点+采集分钟截断，保证同一轮重试命中同一幂等键）。 */
    public WeatherObservationMessage toMessage(WeatherObservation obs, String collectionId) {
        try {
            return new WeatherObservationMessage(
                    "1.0",
                    "OPEN_METEO",
                    obs.locationKey(),
                    collectionId,
                    obs.collectedAt(),
                    obs.observedAt(),
                    toPayload(obs));
        } catch (Exception e) {
            throw new IllegalStateException("观测消息序列化失败", e);
        }
    }

    private JsonNode toPayload(WeatherObservation obs) {
        try {
            return objectMapper.readTree("""
                {
                  "locationKey": "%s",
                  "temperatureC": %s,
                  "relativeHumidity": %s,
                  "precipitation": %s,
                  "weatherCode": %s,
                  "windSpeed": %s,
                  "temperatureUnit": "celsius",
                  "precipitationUnit": "mm"
                }
                """.formatted(
                        obs.locationKey(),
                        obs.temperatureC() == null ? "null" : obs.temperatureC(),
                        obs.relativeHumidity() == null ? "null" : obs.relativeHumidity(),
                        obs.precipitation() == null ? "null" : obs.precipitation(),
                        obs.weatherCode() == null ? "null" : obs.weatherCode(),
                        obs.windSpeed() == null ? "null" : obs.windSpeed()));
        } catch (Exception e) {
            throw new IllegalStateException("观测 payload 构建失败", e);
        }
    }

    /**
     * Open-Meteo 在 {@code timezone=UTC} 时返回分钟精度且不带时区的时间（如 {@code 2026-12-07T09:30}）；
     * 这里兼容带秒/带偏移的写法，无偏移一律按 UTC 解释。
     */
    static Instant parseObservedAt(String text) {
        if (text == null || text.isBlank()) {
            return null;
        }
        try {
            return OffsetDateTime.parse(text, OFFSET_DATE_TIME).toInstant();
        } catch (DateTimeParseException e) {
            try {
                return LocalDateTime.parse(text, DateTimeFormatter.ISO_LOCAL_DATE_TIME)
                        .toInstant(ZoneOffset.UTC);
            } catch (DateTimeParseException stillInvalid) {
                throw new IllegalArgumentException("open-meteo 返回无法解析的观测时间: " + text, e);
            }
        }
    }

    /** 裁剪后的天气观测数据（不含无界供应商原文）。 */
    public record WeatherObservation(
            String locationKey,
            Instant collectedAt,
            Instant observedAt,
            Double temperatureC,
            Integer relativeHumidity,
            Double precipitation,
            Integer weatherCode,
            Double windSpeed) {
    }
}
