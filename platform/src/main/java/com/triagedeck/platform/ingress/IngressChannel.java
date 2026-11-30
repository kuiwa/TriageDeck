package com.triagedeck.platform.ingress;

import java.util.function.Consumer;

/**
 * 告警消息入口通道抽象。
 * 消费端只关心「收到字符串载荷」，不关心底层是 Kafka topic 还是 Redis list/stream。
 * Kafka 与 Redis 各自实现，互不可见，通过 app.alert.ingress.mode 切换。
 */
public interface IngressChannel {

    String type();

    void subscribe(Consumer<String> onMessage);

    default void start() {}

    default void stop() {}
}