package com.triagedeck.alert.weather;

import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

/**
 * 天气观测独立消费者（ADR-0016 §3）：
 * 独立 Kafka listener 与 consumer group，不依赖 app.alert.ingress.mode（该开关仅控制现有规范化告警入口）。
 */
@Component
public class WeatherKafkaListener {

    private final WeatherKafkaConsumerService consumerService;

    public WeatherKafkaListener(WeatherKafkaConsumerService consumerService) {
        this.consumerService = consumerService;
    }

    @KafkaListener(
            topics = "${app.kafka.topics.weather-observation}",
            groupId = "${app.kafka.consumer.group.weather}")
    public void onMessage(ConsumerRecord<String, String> record) {
        consumerService.handle(record.topic(), record.partition(), record.offset(), record.value());
    }
}
