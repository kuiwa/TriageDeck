package com.triagedeck.alert.weather;

import java.time.temporal.ChronoUnit;
import java.util.Set;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.triagedeck.platform.event.WeatherObservationMessage;

/**
 * 天气采集调度器（ADR-0016 §1、ADR-0017 §3）：
 * 定时任务按 {@link WeatherConfigService} 的注册城市轮询，为空时回退 {@code app.weather.locations}；
 * 按地点隔离，单地点失败仅记结构化错误，不阻断同轮其他地点；
 * 不写告警 Repository，仅将裁剪后的观测发布到 weather.observation。
 */
@Component
public class WeatherCollector {

    private static final Logger log = LoggerFactory.getLogger(WeatherCollector.class);

    private final WeatherProperties properties;
    private final WeatherConfigService configService;
    private final OpenMeteoAdapter adapter;
    private final KafkaTemplate<String, String> kafkaTemplate;
    private final ObjectMapper objectMapper;
    private final String topic;

    public WeatherCollector(WeatherProperties properties, WeatherConfigService configService,
            OpenMeteoAdapter adapter, KafkaTemplate<String, String> kafkaTemplate,
            ObjectMapper objectMapper,
            @Value("${app.kafka.topics.weather-observation}") String topic) {
        this.properties = properties;
        this.configService = configService;
        this.adapter = adapter;
        this.kafkaTemplate = kafkaTemplate;
        this.objectMapper = objectMapper;
        this.topic = topic;
    }

    @Scheduled(fixedDelayString = "${app.weather.poll-interval}")
    public void collectAll() {
        if (!properties.isEnabled()) {
            return;
        }
        Set<String> locations = configService.locations();
        if (locations.isEmpty()) {
            locations = Set.copyOf(properties.getLocations());
        }
        for (String location : locations) {
            try {
                collectAndPublish(location);
            } catch (Exception e) {
                log.error("action=weather_collect_failed location={} error={}", location, e.getClass().getSimpleName());
            }
        }
    }

    /** 采集指定城市并发布到 weather.observation（供定时任务与手动拉取端点复用）。 */
    public void collectAndPublish(String location) {
        OpenMeteoAdapter.WeatherObservation obs = adapter.collect(location);
        String collectionId = "obs:" + location + ":" + obs.collectedAt().truncatedTo(ChronoUnit.MINUTES);
        WeatherObservationMessage msg = adapter.toMessage(obs, collectionId);
        String json;
        try {
            json = objectMapper.writeValueAsString(msg);
        } catch (Exception e) {
            throw new IllegalStateException("观测消息序列化失败", e);
        }
        kafkaTemplate.send(topic, location, json);
        log.info("action=weather_collect location={} collectionId={} observedAt={}",
                location, collectionId, obs.observedAt());
    }
}
