package com.triagedeck.alert.kafka;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import java.util.function.Consumer;

import com.triagedeck.platform.ingress.IngressChannel;

/**
 * Kafka 实现的告警入口通道。
 * <p>
 * 实际的 {@code @KafkaListener} 监听保留在现有 {@link AlertIngestListener} 中，
 * 本类仅作为 {@link IngressChannel} 的 Kafka 实现，通过 {@code @ConditionalOnProperty}
 * 控制是否启用，与 Redis 实现互斥切换。两者共享同一个 {@link AlertKafkaConsumerService}，
 * 不会重复消费同一条消息。
 */
@Component
@ConditionalOnProperty(name = "app.alert.ingress.mode", havingValue = "kafka", matchIfMissing = true)
public class KafkaIngressChannel implements IngressChannel {

    @Override
    public String type() {
        return "kafka";
    }

    @Override
    public void subscribe(Consumer<String> onMessage) {
        // Kafka 由 AlertIngestListener 的 @KafkaListener 驱动，本方法无需主动订阅。
    }
}