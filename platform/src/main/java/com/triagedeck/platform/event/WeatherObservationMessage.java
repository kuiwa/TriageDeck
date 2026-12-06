package com.triagedeck.platform.event;

import java.time.Instant;

import com.fasterxml.jackson.databind.JsonNode;

/**
 * 天气观测消息（platform 版本化观测 envelope，02b-contract.md §6.3）。
 * DTO 放 platform：alert 消费者与未来其他模块均只依赖 platform，不跨模块 import alert 内部层。
 */
public record WeatherObservationMessage(
        String version,
        String source,
        String locationKey,
        String collectionId,
        Instant collectedAt,
        Instant observedAt,
        JsonNode payload) {
}
