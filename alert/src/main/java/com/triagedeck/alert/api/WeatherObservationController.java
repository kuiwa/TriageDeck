package com.triagedeck.alert.api;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.triagedeck.alert.weather.WeatherObservationRepository;
import com.triagedeck.alert.weather.WeatherRuleService;
import com.triagedeck.platform.error.ApiError;
import com.triagedeck.platform.i18n.Messages;
import com.triagedeck.platform.security.RequirePermission;
import com.triagedeck.platform.trace.TraceIds;

/**
 * 天气观测曲线（ADR-0021）：按城市 + 业务日期返回当天观测点与各点级别。
 * 权限沿用 {@code alert:read}，因为入口是告警详情页；不暴露原始供应商 payload。
 */
@RestController
public class WeatherObservationController {

    private static final Logger log = LoggerFactory.getLogger(WeatherObservationController.class);

    private final WeatherObservationRepository repository;
    private final WeatherRuleService ruleService;
    private final ObjectMapper objectMapper;
    private final TraceIds traceIds;
    private final ZoneId businessZone;

    public WeatherObservationController(WeatherObservationRepository repository,
            WeatherRuleService ruleService, ObjectMapper objectMapper, TraceIds traceIds,
            @Value("${app.business-zone:Asia/Shanghai}") String businessZone) {
        this.repository = repository;
        this.ruleService = ruleService;
        this.objectMapper = objectMapper;
        this.traceIds = traceIds;
        this.businessZone = ZoneId.of(businessZone);
    }

    @GetMapping("/api/weather/observations")
    @RequirePermission(obj = "alert", act = "read")
    public ResponseEntity<Object> observations(
            @RequestParam String locationKey,
            @RequestParam(required = false) String date) {
        if (locationKey == null || locationKey.isBlank()) {
            return ResponseEntity.badRequest().body(new ApiError(
                    "VALIDATION_FAILED", Messages.get("error.weather.invalid"), traceIds.current()));
        }
        LocalDate day;
        try {
            day = date == null || date.isBlank() ? LocalDate.now(businessZone) : LocalDate.parse(date);
        } catch (DateTimeParseException e) {
            return ResponseEntity.badRequest().body(new ApiError(
                    "VALIDATION_FAILED", Messages.get("error.timeInvalid", "2026-12-08"), traceIds.current()));
        }

        Instant from = day.atStartOfDay(businessZone).toInstant();
        Instant to = day.plusDays(1).atStartOfDay(businessZone).toInstant();
        String key = locationKey.strip().toLowerCase(java.util.Locale.ROOT);

        List<WeatherObservationPoint> points = new ArrayList<>();
        for (WeatherObservationRepository.StoredObservation row
                : repository.findBetween(key, from, to)) {
            WeatherObservationPoint point = toPoint(key, row);
            if (point != null) {
                points.add(point);
            }
        }
        return ResponseEntity.ok(new WeatherObservationSeries(key, day.toString(), points));
    }

    private WeatherObservationPoint toPoint(String locationKey,
            WeatherObservationRepository.StoredObservation row) {
        if (row.payload() == null || row.payload().isBlank()) {
            return null;
        }
        try {
            JsonNode payload = objectMapper.readTree(row.payload());
            WeatherRuleService.Evaluation evaluation = ruleService.evaluate(payload, locationKey);
            Double temperature = payload.path("temperatureC").isNumber()
                    ? payload.path("temperatureC").asDouble() : null;
            Double precipitation = payload.path("precipitation").isNumber()
                    ? payload.path("precipitation").asDouble() : null;
            return new WeatherObservationPoint(row.observedAt(), temperature, precipitation,
                    evaluation.severity().name());
        } catch (Exception e) {
            log.warn("action=weather_observation_point_skipped location={} observedAt={} error={}",
                    locationKey, row.observedAt(), e.getClass().getSimpleName());
            return null;
        }
    }

    public record WeatherObservationPoint(Instant observedAt, Double temperatureC,
            Double precipitationMm, String severity) {
    }

    public record WeatherObservationSeries(String locationKey, String date,
            List<WeatherObservationPoint> points) {
    }
}
