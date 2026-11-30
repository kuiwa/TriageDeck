package com.triagedeck.alert.redis;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

import java.util.function.Consumer;

import com.triagedeck.alert.domain.AlertIngestCommand;
import com.triagedeck.alert.domain.Ingress;
import com.triagedeck.alert.domain.Severity;
import com.triagedeck.alert.service.AlertIngestService;
import com.triagedeck.platform.ingress.IngressChannel;

import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;

import java.time.Duration;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Redis 实现的告警入口通道。
 * <p>
 * 通过 {@link StringRedisTemplate} {@code BLPOP} 阻塞读取 {@code app.alert.redis.list-key} 指定的列，
 * 收到载荷后先做基于内容哈希的短期去重（{@code SETNX ... EX ttl}），命中则跳过；
 * 未命中则交给现有 {@link AlertIngestService} 执行业务去重与 upsert。
 * <p>
 * 启动在虚拟线程中运行阻塞读取循环，不占用 Spring 调度线程池。
 */
@Component
@ConditionalOnProperty(name = "app.alert.ingress.mode", havingValue = "redis")
public class RedisIngressChannel implements IngressChannel, AutoCloseable {

    private static final Logger log = LoggerFactory.getLogger(RedisIngressChannel.class);

    private static final String SEEN_PREFIX = "alert:ingest:seen:";

    private final StringRedisTemplate redisTemplate;
    private final AlertIngestService ingestService;
    private final String listKey;
    private final Duration dedupeTtl;

    private volatile Thread listenerThread;
    private volatile boolean running = true;

    public RedisIngressChannel(
            StringRedisTemplate redisTemplate,
            AlertIngestService ingestService,
            @Value("${app.alert.redis.list-key:alert:ingested}") String listKey,
            @Value("${app.alert.redis.dedupe-ttl:300000}") long dedupeTtlMillis) {
        this.redisTemplate = redisTemplate;
        this.ingestService = ingestService;
        this.listKey = listKey;
        this.dedupeTtl = Duration.ofMillis(dedupeTtlMillis);
    }

    @Override
    public String type() {
        return "redis";
    }

    @Override
    public void subscribe(Consumer<String> onMessage) {
        // Redis 由启动后的阻塞线程驱动，本方法无需主动订阅；保留接口一致性。
    }

    @PostConstruct
    public void start() {
        listenerThread = Thread.startVirtualThread(this::pollLoop);
        log.info("action=redis_ingress_start listKey={} dedupeTtl={}", listKey, dedupeTtl);
    }

    @PreDestroy
    @Override
    public void close() {
        running = false;
        if (listenerThread != null) {
            listenerThread.interrupt();
        }
        log.info("action=redis_ingress_stop listKey={}", listKey);
    }

    private void pollLoop() {
        while (running) {
            try {
                // BLPOP：阻塞左出，最多等待 60 秒；超时后循环再检查 running 标志
                String payload = redisTemplate.opsForList().leftPop(listKey, Duration.ofSeconds(60));
                if (payload == null || payload.isBlank()) {
                    continue;
                }
                handlePayload(payload);
            } catch (Exception e) {
                if (e instanceof InterruptedException) {
                    Thread.currentThread().interrupt();
                    break;
                }
                if (running) {
                    log.error("action=redis_ingress_poll_error error={}", e.getClass().getSimpleName());
                }
            }
        }
    }

    void handlePayload(String payload) {
        // Redis 侧短期去重：基于内容哈希的 SETNX，命中则跳过
        String dedupeKey = SEEN_PREFIX + sha256(payload);
        Boolean set = redisTemplate.opsForValue().setIfAbsent(dedupeKey, "1", dedupeTtl);
        if (Boolean.FALSE.equals(set)) {
            log.info("action=redis_ingest_skipped_dedupe reason=duplicate_payload");
            return;
        }

        try {
            AlertIngestCommand command = parse(payload);
            ingestService.ingest(command, Ingress.KAFKA);
            log.info("action=redis_ingest source={} type={} resourceId={}",
                    command.source(), command.type(), command.resourceId());
        } catch (Exception e) {
            log.error("action=redis_ingest_error error={}", e.getClass().getSimpleName());
        }
    }

    private AlertIngestCommand parse(String payload) {
        try {
            com.fasterxml.jackson.databind.ObjectMapper mapper = new com.fasterxml.jackson.databind.ObjectMapper();
            mapper.registerModule(new com.fasterxml.jackson.datatype.jsr310.JavaTimeModule());
            var node = mapper.readTree(payload);
            String source = required(node, "source");
            String type = required(node, "type");
            String resourceId = required(node, "resourceId");
            String eventCode = optional(node, "eventCode");
            String severityStr = required(node, "severity");
            String message = required(node, "message");
            String occurredAt = required(node, "occurredAt");
            var payloadNode = node.has("payload") ? node.get("payload") : null;

            Severity severity;
            try {
                severity = Severity.valueOf(severityStr.strip().toUpperCase(java.util.Locale.ROOT));
            } catch (IllegalArgumentException ex) {
                throw new IllegalArgumentException("非法 severity: " + severityStr);
            }

            com.fasterxml.jackson.databind.JsonNode payloadJson;
            if (payloadNode == null || payloadNode.isNull()) {
                // 与 Kafka / HTTP 入口一致：缺省 payload 视为 null，由 service 落成 "{}"
                payloadJson = null;
            } else if (payloadNode.isObject()) {
                payloadJson = payloadNode;
            } else {
                throw new IllegalArgumentException("payload 必须是 JSON 对象");
            }

            return new AlertIngestCommand(
                    source,
                    type,
                    resourceId,
                    eventCode,
                    severity,
                    message,
                    java.time.Instant.parse(occurredAt),
                    payloadJson);
        } catch (com.fasterxml.jackson.core.JsonProcessingException e) {
            throw new IllegalArgumentException("非法 JSON 载荷: " + e.getMessage(), e);
        }
    }

    private static String required(com.fasterxml.jackson.databind.JsonNode node, String field) {
        var n = node.get(field);
        if (n == null || n.isNull()) {
            throw new IllegalArgumentException("缺少字段: " + field);
        }
        return n.asText();
    }

    private static String optional(com.fasterxml.jackson.databind.JsonNode node, String field) {
        var n = node.get(field);
        if (n == null || n.isNull()) {
            return null;
        }
        return n.asText();
    }

    private static String sha256(String input) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] hash = md.digest(input.getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder();
            for (byte b : hash) {
                sb.append(String.format("%02x", b));
            }
            return sb.toString();
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 不可用", e);
        }
    }
}