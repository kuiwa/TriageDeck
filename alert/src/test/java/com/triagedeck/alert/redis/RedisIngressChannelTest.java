package com.triagedeck.alert.redis;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Duration;

import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;

import com.triagedeck.alert.domain.AlertIngestCommand;
import com.triagedeck.alert.domain.Ingress;
import com.triagedeck.alert.domain.Severity;
import com.triagedeck.alert.service.AlertIngestService;

class RedisIngressChannelTest {

    private static final String VALID_PAYLOAD =
            "{\"source\":\"device-simulator\",\"type\":\"threshold\",\"resourceId\":\"device-1\","
                    + "\"eventCode\":\"CPU_HIGH\",\"severity\":\"CRITICAL\","
                    + "\"message\":\"device-1 metric 92%\",\"occurredAt\":\"2026-11-27T05:00:00Z\","
                    + "\"payload\":{\"metric\":92}}";

    /** 与 Kafka/HTTP 入口一致：payload 字段可省略。 */
    private static final String PAYLOAD_WITHOUT_PAYLOAD_OBJECT =
            "{\"source\":\"device-simulator\",\"type\":\"threshold\",\"resourceId\":\"device-2\","
                    + "\"severity\":\"HIGH\",\"message\":\"device-2 metric 80%\","
                    + "\"occurredAt\":\"2026-11-27T05:00:00Z\"}";

    @Test
    void should_return_redis_type() {
        RedisIngressChannel channel = newChannel(true);
        assertThat(channel.type()).isEqualTo("redis");
    }

    @Test
    void should_skip_when_dedupe_hits() {
        var redisTemplate = mockRedisTemplate(true);
        var ingestService = mock(AlertIngestService.class);
        var channel = new RedisIngressChannel(redisTemplate, ingestService, "alert:ingested", 300000L);

        channel.handlePayload(VALID_PAYLOAD);

        verify(ingestService, never()).ingest(any(), any());
    }

    @Test
    void should_ingest_when_dedupe_misses() {
        var redisTemplate = mockRedisTemplate(false);
        var ingestService = mock(AlertIngestService.class);
        var channel = new RedisIngressChannel(redisTemplate, ingestService, "alert:ingested", 300000L);

        channel.handlePayload(VALID_PAYLOAD);

        verify(ingestService).ingest(any(AlertIngestCommand.class), eq(Ingress.KAFKA));
        ArgumentCaptor<AlertIngestCommand> captor = ArgumentCaptor.forClass(AlertIngestCommand.class);
        verify(ingestService).ingest(captor.capture(), any());
        assertThat(captor.getValue().source()).isEqualTo("device-simulator");
        assertThat(captor.getValue().type()).isEqualTo("threshold");
        assertThat(captor.getValue().resourceId()).isEqualTo("device-1");
        assertThat(captor.getValue().eventCode()).isEqualTo("CPU_HIGH");
        assertThat(captor.getValue().severity()).isEqualTo(Severity.CRITICAL);
    }

    @Test
    void should_ingest_with_null_payload_when_payload_absent() {
        var redisTemplate = mockRedisTemplate(false);
        var ingestService = mock(AlertIngestService.class);
        var channel = new RedisIngressChannel(redisTemplate, ingestService, "alert:ingested", 300000L);

        channel.handlePayload(PAYLOAD_WITHOUT_PAYLOAD_OBJECT);

        ArgumentCaptor<AlertIngestCommand> captor = ArgumentCaptor.forClass(AlertIngestCommand.class);
        verify(ingestService).ingest(captor.capture(), eq(Ingress.KAFKA));
        assertThat(captor.getValue().resourceId()).isEqualTo("device-2");
        assertThat(captor.getValue().payload()).isNull();
    }

    private static RedisIngressChannel newChannel(boolean dedupeHit) {
        return new RedisIngressChannel(mockRedisTemplate(dedupeHit), mock(AlertIngestService.class),
                "alert:ingested", 300000L);
    }

    private static StringRedisTemplate mockRedisTemplate(boolean dedupeHit) {
        var redisTemplate = mock(StringRedisTemplate.class);
        var valueOps = mock(ValueOperations.class);
        when(redisTemplate.opsForValue()).thenReturn(valueOps);
        // setIfAbsent 返回 true 表示 SETNX 成功（未命中，可处理）；false 表示已存在（命中，跳过）
        when(valueOps.setIfAbsent(anyString(), anyString(), any(Duration.class)))
                .thenReturn(!dedupeHit);
        return redisTemplate;
    }
}