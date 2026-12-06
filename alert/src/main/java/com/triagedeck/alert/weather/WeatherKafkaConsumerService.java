package com.triagedeck.alert.weather;

import java.util.List;
import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import com.triagedeck.alert.domain.AlertIngestCommand;
import com.triagedeck.alert.domain.AlertIngestResult;
import com.triagedeck.alert.domain.Fingerprint;
import com.triagedeck.alert.domain.Ingress;
import com.triagedeck.alert.domain.Severity;
import com.triagedeck.alert.repo.AlertActiveRepository;
import com.triagedeck.alert.service.AlertClearService;
import com.triagedeck.alert.service.AlertIngestService;
import com.triagedeck.platform.event.WeatherObservationMessage;
import com.triagedeck.platform.kafka.ProcessedEventStore;

/**
 * 天气观测消费者（ADR-0016 §2、§3）：
 * 先按 Kafka (topic/partition/offset) 幂等，再按 collectionId 做逻辑幂等；
 * 观测快照与告警写入在同一数据库事务内；
 * 仅在本地规则命中后直接调用现有 AlertIngestService（Ingress.KAFKA），不再二次投递 alert.ingested。
 */
@Service
public class WeatherKafkaConsumerService {

    private static final Logger log = LoggerFactory.getLogger(WeatherKafkaConsumerService.class);
    private static final String SOURCE = "OPEN_METEO";
    private static final String TYPE = "WEATHER";
    private static final String EVENT_CODE_HIGH = "WEATHER_TEMP_HIGH";
    private static final double HIGH_TEMP_C = 38.0;
    private static final double RECOVER_TEMP_C = 35.0;

    private final ProcessedEventStore processedEventStore;
    private final WeatherObservationRepository obsRepo;
    private final AlertActiveRepository activeRepo;
    private final AlertIngestService ingestService;
    private final AlertClearService clearService;
    private final ObjectMapper objectMapper;
    private final String consumerGroup;

    public WeatherKafkaConsumerService(ProcessedEventStore processedEventStore,
            WeatherObservationRepository obsRepo, AlertActiveRepository activeRepo,
            AlertIngestService ingestService, AlertClearService clearService,
            ObjectMapper objectMapper,
            @Value("${app.kafka.consumer.group.weather}") String consumerGroup) {
        this.processedEventStore = processedEventStore;
        this.obsRepo = obsRepo;
        this.activeRepo = activeRepo;
        this.ingestService = ingestService;
        this.clearService = clearService;
        this.objectMapper = objectMapper;
        this.consumerGroup = consumerGroup;
    }

    @Transactional
    public UUID handle(String topic, int partition, long offset, String payload) {
        if (!processedEventStore.tryMark(consumerGroup, topic, partition, offset)) {
            log.info("action=weather_skip_offset topic={} partition={} offset={}", topic, partition, offset);
            return null;
        }

        WeatherObservationMessage msg = parse(payload);
        if (msg == null || msg.locationKey() == null || msg.observedAt() == null) {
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
        JsonNode payload = msg.payload();
        Double temp = payload == null || payload.path("temperatureC").isMissingNode()
                ? null : payload.path("temperatureC").asDouble();
        if (temp == null) {
            // 缺少必要指标：不视为正常，也不视为恢复
            log.warn("action=weather_missing_metric location={} observedAt={}", msg.locationKey(), msg.observedAt());
            return;
        }
        if (temp >= HIGH_TEMP_C) {
            ingestHighTemperature(msg, temp);
        } else if (temp <= RECOVER_TEMP_C) {
            tryRecover(msg);
        }
    }

    private void ingestHighTemperature(WeatherObservationMessage msg, double temp) {
        AlertIngestCommand cmd = new AlertIngestCommand(
                SOURCE, TYPE, msg.locationKey(), EVENT_CODE_HIGH,
                Severity.HIGH,
                String.format("高温预警：%s 温度 %.1f°C (>= %.1f°C)", msg.locationKey(), temp, HIGH_TEMP_C),
                msg.observedAt(),
                msg.payload());
        AlertIngestResult result = ingestService.ingest(cmd, Ingress.KAFKA);
        log.info("action=weather_alert_ingested location={} temp={} alertId={} created={}",
                msg.locationKey(), temp, result.id(), result.created());
    }

    private void tryRecover(WeatherObservationMessage msg) {
        // 连续两次成功采集（weather_observation 仅留存成功采集，失败不留记录）均低于恢复阈值，才视为恢复
        List<String> recent = obsRepo.findRecentPayloadsByLocation(msg.locationKey(), 2);
        boolean allRecovered = recent.size() == 2 && recent.stream().allMatch(p -> {
            try {
                JsonNode node = objectMapper.readTree(p);
                Double t = node.path("temperatureC").isMissingNode() ? null : node.path("temperatureC").asDouble();
                return t != null && t <= RECOVER_TEMP_C;
            } catch (Exception e) {
                return false;
            }
        });
        if (!allRecovered) {
            return;
        }
        String fingerprint = Fingerprint.of(
                new AlertIngestCommand(SOURCE, TYPE, msg.locationKey(), EVENT_CODE_HIGH, null, null, null, null))
                .value();
        activeRepo.findByFingerprint(fingerprint).ifPresent(row -> {
            try {
                clearService.clear(row.id(), "天气自动恢复：连续两次采集温度 <= " + RECOVER_TEMP_C + "°C", "SYSTEM");
                log.info("action=weather_auto_cleared location={} alertId={} fingerprint={}",
                        msg.locationKey(), row.id(), fingerprint);
            } catch (Exception e) {
                log.warn("action=weather_auto_clear_failed location={} alertId={} error={}",
                        msg.locationKey(), row.id(), e.getClass().getSimpleName());
            }
        });
    }

    private WeatherObservationMessage parse(String payload) {
        if (payload == null || payload.isBlank()) {
            return null;
        }
        try {
            return objectMapper.readValue(payload, WeatherObservationMessage.class);
        } catch (Exception e) {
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
