package com.triagedeck.alert.weather;

import java.io.IOException;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.triagedeck.alert.domain.AlertIngestCommand;
import com.triagedeck.alert.domain.AlertIngestResult;
import com.triagedeck.alert.domain.Ingress;
import com.triagedeck.alert.domain.Severity;
import com.triagedeck.alert.repo.AlertActiveRepository;
import com.triagedeck.alert.service.AlertIngestService;
import com.triagedeck.platform.event.WeatherObservationMessage;
import com.triagedeck.platform.kafka.ProcessedEventStore;

/**
 * 天气观测消费者（ADR-0016 §2、§3）：
 * 先按 Kafka (topic/partition/offset) 幂等，再按 collectionId 做逻辑幂等；
 * 观测快照与告警写入在同一数据库事务内；
 * 按 JSON 门限生成每日天气告警并直接调用现有 AlertIngestService（Ingress.KAFKA），不再二次投递 alert.ingested。
 */
@Service
public class WeatherKafkaConsumerService {

    private static final Logger log = LoggerFactory.getLogger(WeatherKafkaConsumerService.class);
    private static final String SOURCE = "OPEN_METEO";
    private static final String TYPE = "WEATHER";

    private final ProcessedEventStore processedEventStore;
    private final WeatherObservationRepository obsRepo;
    private final AlertActiveRepository activeRepo;
    private final AlertIngestService ingestService;
    private final WeatherRuleService ruleService;
    private final WeatherConfigService configService;
    private final ObjectMapper objectMapper;
    private final String consumerGroup;
    private final ZoneId businessZone;

    public WeatherKafkaConsumerService(ProcessedEventStore processedEventStore,
            WeatherObservationRepository obsRepo, AlertActiveRepository activeRepo,
            AlertIngestService ingestService, WeatherRuleService ruleService,
            WeatherConfigService configService, ObjectMapper objectMapper,
            @Value("${app.business-zone:Asia/Shanghai}") String businessZone,
            @Value("${app.kafka.consumer.group.weather}") String consumerGroup) {
        this.processedEventStore = processedEventStore;
        this.obsRepo = obsRepo;
        this.activeRepo = activeRepo;
        this.ingestService = ingestService;
        this.ruleService = ruleService;
        this.configService = configService;
        this.objectMapper = objectMapper;
        this.consumerGroup = consumerGroup;
        this.businessZone = ZoneId.of(businessZone);
    }

    @Transactional
    public UUID handle(String topic, int partition, long offset, String payload) {
        if (!processedEventStore.tryMark(consumerGroup, topic, partition, offset)) {
            log.info("action=weather_skip_offset topic={} partition={} offset={}", topic, partition, offset);
            return null;
        }

        WeatherObservationMessage msg = parse(payload);
        if (msg == null || msg.locationKey() == null || msg.observedAt() == null
                || msg.collectedAt() == null) {
            throw new WeatherIngestException("非法观测消息");
        }

        // collectionId 逻辑幂等：同一采集轮次重试（新 offset、相同 collectionId）不重复入库、不重复计数
        boolean inserted = obsRepo.insertIfAbsent(msg.collectionId(), msg.source(), msg.locationKey(),
                msg.observedAt(), msg.collectedAt(), msg.payload());
        if (!inserted) {
            log.info("action=weather_skip_collection collectionId={}", msg.collectionId());
            return null;
        }

        log.info("action=weather_observation_stored location={} collectionId={} observedAt={}",
                msg.locationKey(), msg.collectionId(), msg.observedAt());

        evaluate(msg);
        return null;
    }

    private void evaluate(WeatherObservationMessage msg) {
        if (configService.excludes(msg.locationKey())) {
            log.info("action=weather_daily_skipped_unregistered location={}", msg.locationKey());
            return;
        }
        WeatherRuleService.Evaluation evaluation = ruleService.evaluate(msg.payload(), msg.locationKey());
        if (!evaluation.hasMeasurement()) {
            log.warn("action=weather_missing_metric location={} observedAt={}",
                    msg.locationKey(), msg.observedAt());
            return;
        }
        LocalDate weatherDate = msg.observedAt().atZone(businessZone).toLocalDate();
        if (!weatherDate.equals(LocalDate.now(businessZone))) {
            log.info("action=weather_daily_skip_expired location={} weatherDate={}",
                    msg.locationKey(), weatherDate);
            return;
        }

        String eventCode = WeatherAlertExpiryService.eventCode(weatherDate);
        var alertPayload = objectMapper.createObjectNode();
        if (msg.payload() != null && msg.payload().isObject()) {
            alertPayload.setAll((com.fasterxml.jackson.databind.node.ObjectNode) msg.payload());
        }
        alertPayload.put("weatherDate", weatherDate.toString());
        alertPayload.put("severity", evaluation.severity().name());
        alertPayload.put("observedAt", msg.observedAt().toString());
        alertPayload.put("collectedAt", msg.collectedAt().toString());
        alertPayload.set("severityThresholds", ruleService.thresholdsJson());
        WeatherRuleService.ThresholdPolicy policy = ruleService.policyFor(msg.locationKey());
        ObjectNode effectiveThresholds = objectMapper.createObjectNode();
        effectiveThresholds.set("temperatureHigh", toJson(policy.temperatureHigh()));
        effectiveThresholds.set("temperatureLow", toJson(policy.temperatureLow()));
        effectiveThresholds.set("precipitationHigh", toJson(policy.precipitationHigh()));
        alertPayload.set("effectiveThresholds", effectiveThresholds);
        alertPayload.put("matchedTemperatureThreshold", evaluation.temperatureThreshold());
        alertPayload.put("matchedTemperatureDirection", evaluation.temperatureDirection());
        alertPayload.put("matchedPrecipitationThreshold", evaluation.precipitationThreshold());
        AlertIngestCommand cmd = new AlertIngestCommand(
                SOURCE, TYPE, msg.locationKey(), eventCode,
                evaluation.severity(),
                alertMessage(msg.locationKey(), weatherDate, evaluation),
                // 事件时间用实际采集时间；供应商 observedAt 只保留在 payload 中用于溯源
                msg.collectedAt(),
                alertPayload);
        AlertIngestResult result = ingestService.ingest(cmd, Ingress.KAFKA);
        int updated = activeRepo.updateWeatherDailySeverity(result.id(), evaluation.severity());
        if (updated != 1) {
            throw new WeatherIngestException("天气日报级别更新失败");
        }
        log.info("action=weather_daily_alert_updated location={} weatherDate={} severity={} alertId={} created={} "
                        + "observedAt={} collectedAt={}",
                msg.locationKey(), weatherDate, evaluation.severity(), result.id(), result.created(),
                msg.observedAt(), msg.collectedAt());
    }

    private static String alertMessage(String location, LocalDate weatherDate,
            WeatherRuleService.Evaluation evaluation) {
        String temperature = evaluation.temperatureC() == null
                ? "—" : String.format(Locale.ROOT, "%.1f°C", evaluation.temperatureC());
        String precipitation = evaluation.precipitationMm() == null
                ? "—" : String.format(Locale.ROOT, "%.1fmm", evaluation.precipitationMm());
        return String.format(Locale.ROOT, "天气日报：%s（%s），气温 %s，当前降水 %s，级别 %s（%s）",
                location, weatherDate, temperature, precipitation, evaluation.severity(),
                thresholdSummary(evaluation));
    }

    /** 最终级别的生效门限，例如「气温≤10.0°C / 降水≥10.0mm」；完全没有门限时说明未达阈值。 */
    static String thresholdSummary(WeatherRuleService.Evaluation evaluation) {
        List<String> parts = new ArrayList<>();
        if (evaluation.temperatureThreshold() != null) {
            boolean low = "LOW".equals(evaluation.temperatureDirection());
            parts.add(String.format(Locale.ROOT, "气温%s%.1f°C",
                    low ? "≤" : "≥", evaluation.temperatureThreshold()));
        }
        if (evaluation.precipitationThreshold() != null) {
            parts.add(String.format(Locale.ROOT, "降水≥%.1fmm", evaluation.precipitationThreshold()));
        }
        return parts.isEmpty() ? "未达阈值" : String.join(" / ", parts);
    }

    private ObjectNode toJson(java.util.Map<Severity, Double> thresholds) {
        ObjectNode node = objectMapper.createObjectNode();
        for (Severity severity : List.of(Severity.LOW, Severity.MEDIUM, Severity.HIGH, Severity.CRITICAL)) {
            Double value = thresholds.get(severity);
            if (value != null) {
                node.put(severity.name(), value);
            }
        }
        return node;
    }

    private WeatherObservationMessage parse(String payload) {
        if (payload == null || payload.isBlank()) {
            return null;
        }
        try {
            return objectMapper.readValue(payload, WeatherObservationMessage.class);
        } catch (IOException e) {
            throw new WeatherIngestException("观测消息解析失败", e);
        }
    }

    public static class WeatherIngestException extends RuntimeException {
        public WeatherIngestException(String message) {
            super(message);
        }

        public WeatherIngestException(String message, Throwable cause) {
            super(message, cause);
        }
    }
}
