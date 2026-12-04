package com.triagedeck.alert.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.triagedeck.alert.domain.AlertDetail;
import com.triagedeck.alert.domain.AlertQuery;
import com.triagedeck.alert.domain.AlertSlice;
import io.micrometer.observation.Observation;
import io.micrometer.observation.ObservationRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DataAccessException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.util.HexFormat;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Component
public class AlertReadCache {

    private static final Logger log = LoggerFactory.getLogger(AlertReadCache.class);

    private static final String PREFIX = "triagedeck:alert:cache:v1:";
    private static final String ACTIVE_LIST_GENERATION_KEY = PREFIX + "active:list:generation";
    private static final Duration CACHE_TTL = Duration.ofSeconds(10);
    private static final Duration DETAIL_GENERATION_TTL = Duration.ofMinutes(10);
    private static final int MAX_VALUE_BYTES = 256 * 1024;
    private static final int DEFAULT_PAGE_SIZE = 20;
    private static final int LAST_CACHEABLE_PAGE = 2;

    private static final DefaultRedisScript<Long> INCREMENT_WITH_TTL = new DefaultRedisScript<>(
            "local value = redis.call('INCR', KEYS[1])\n"
                    + "redis.call('EXPIRE', KEYS[1], ARGV[1])\n"
                    + "return value",
            Long.class);

    private final StringRedisTemplate redis;
    private final ObjectMapper objectMapper;
    private final ObservationRegistry observationRegistry;
    private final boolean enabled;

    public AlertReadCache(
            StringRedisTemplate redis,
            ObjectMapper objectMapper,
            ObservationRegistry observationRegistry,
            @Value("${app.alert.cache.enabled:false}") boolean enabled) {
        this.redis = redis;
        this.objectMapper = objectMapper;
        this.observationRegistry = observationRegistry;
        this.enabled = enabled;
    }

    public PageLookup lookupActivePage(AlertQuery query, int page, int size) {
        if (!enabled || !isCacheablePage(query, page, size)) {
            recordOutcome("active_list", "bypass");
            return PageLookup.bypass();
        }

        try {
            String generation = readGeneration(ACTIVE_LIST_GENERATION_KEY);
            String key = activePageKey(generation, query, page, size);
            String json = redis.opsForValue().get(key);
            if (json == null) {
                recordOutcome("active_list", "miss");
                return PageLookup.miss(generation);
            }
            try {
                AlertSlice value = objectMapper.readValue(json, AlertSlice.class);
                if (value == null || value.rows() == null) {
                    deleteInvalidEntry(key, "active_list");
                    recordOutcome("active_list", "invalid");
                    return PageLookup.miss(generation);
                }
                recordOutcome("active_list", "hit");
                return PageLookup.hit(generation, value);
            } catch (JsonProcessingException ex) {
                deleteInvalidEntry(key, "active_list");
                recordOutcome("active_list", "invalid");
                return PageLookup.miss(generation);
            }
        } catch (DataAccessException | NumberFormatException ex) {
            recordOutcome("active_list", "error");
            log.warn("action=alert_cache_read_failed cacheType=active_list error={}",
                    ex.getClass().getSimpleName());
            return PageLookup.bypass();
        }
    }

    public void cacheActivePage(PageLookup lookup, AlertQuery query, int page, int size,
                                AlertSlice value) {
        if (!lookup.cacheable()) {
            return;
        }

        try {
            if (!lookup.generation().equals(readGeneration(ACTIVE_LIST_GENERATION_KEY))) {
                recordOutcome("active_list", "stale_fill_skipped");
                return;
            }
            writeValue(activePageKey(lookup.generation(), query, page, size), value, "active_list");
        } catch (DataAccessException | NumberFormatException ex) {
            recordOutcome("active_list", "write_error");
            log.warn("action=alert_cache_write_failed cacheType=active_list error={}",
                    ex.getClass().getSimpleName());
        }
    }

    public DetailLookup lookupActiveDetail(UUID alertId) {
        if (!enabled) {
            recordOutcome("active_detail", "bypass");
            return DetailLookup.bypass();
        }

        String generationKey = activeDetailGenerationKey(alertId);
        try {
            String generation = readGeneration(generationKey);
            String key = activeDetailKey(alertId, generation);
            String json = redis.opsForValue().get(key);
            if (json == null) {
                recordOutcome("active_detail", "miss");
                return DetailLookup.miss(generation);
            }
            try {
                AlertDetail value = objectMapper.readValue(json, AlertDetail.class);
                if (value == null || !"ACTIVE".equals(value.status())) {
                    deleteInvalidEntry(key, "active_detail");
                    recordOutcome("active_detail", "invalid");
                    return DetailLookup.miss(generation);
                }
                recordOutcome("active_detail", "hit");
                return DetailLookup.hit(generation, value);
            } catch (JsonProcessingException ex) {
                deleteInvalidEntry(key, "active_detail");
                recordOutcome("active_detail", "invalid");
                return DetailLookup.miss(generation);
            }
        } catch (DataAccessException | NumberFormatException ex) {
            recordOutcome("active_detail", "error");
            log.warn("action=alert_cache_read_failed cacheType=active_detail alertId={} error={}",
                    alertId, ex.getClass().getSimpleName());
            return DetailLookup.bypass();
        }
    }

    public void cacheActiveDetail(UUID alertId, DetailLookup lookup, AlertDetail value) {
        if (!lookup.cacheable() || !"ACTIVE".equals(value.status())) {
            return;
        }

        try {
            String currentGeneration = readGeneration(activeDetailGenerationKey(alertId));
            if (!lookup.generation().equals(currentGeneration)) {
                recordOutcome("active_detail", "stale_fill_skipped");
                return;
            }
            writeValue(activeDetailKey(alertId, lookup.generation()), value, "active_detail");
        } catch (DataAccessException | NumberFormatException ex) {
            recordOutcome("active_detail", "write_error");
            log.warn("action=alert_cache_write_failed cacheType=active_detail alertId={} error={}",
                    alertId, ex.getClass().getSimpleName());
        }
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void invalidateAfterCommit(AlertCacheInvalidationEvent event) {
        if (!enabled) {
            return;
        }

        try {
            Long generation = redis.opsForValue().increment(ACTIVE_LIST_GENERATION_KEY);
            if (generation == null) {
                recordOutcome("active_list", "invalidation_error");
                log.warn("action=alert_cache_invalidation_failed cacheType=active_list reason=missing_generation");
            } else {
                recordOutcome("active_list", "invalidated");
            }
        } catch (DataAccessException ex) {
            recordOutcome("active_list", "invalidation_error");
            log.warn("action=alert_cache_invalidation_failed cacheType=active_list error={}",
                    ex.getClass().getSimpleName());
        }

        try {
            Long generation = redis.execute(INCREMENT_WITH_TTL, List.of(activeDetailGenerationKey(event.alertId())),
                    String.valueOf(DETAIL_GENERATION_TTL.toSeconds()));
            if (generation == null) {
                recordOutcome("active_detail", "invalidation_error");
                log.warn("action=alert_cache_invalidation_failed cacheType=active_detail alertId={} reason=missing_generation",
                        event.alertId());
            } else {
                recordOutcome("active_detail", "invalidated");
            }
        } catch (DataAccessException ex) {
            recordOutcome("active_detail", "invalidation_error");
            log.warn("action=alert_cache_invalidation_failed cacheType=active_detail alertId={} error={}",
                    event.alertId(), ex.getClass().getSimpleName());
        }
    }

    private void writeValue(String key, Object value, String cacheType) {
        final String json;
        try {
            json = objectMapper.writeValueAsString(value);
        } catch (JsonProcessingException ex) {
            recordOutcome(cacheType, "serialization_error");
            log.warn("action=alert_cache_write_failed cacheType={} reason=serialization error={}",
                    cacheType, ex.getClass().getSimpleName());
            return;
        }

        int sizeBytes = json.getBytes(StandardCharsets.UTF_8).length;
        if (sizeBytes > MAX_VALUE_BYTES) {
            recordOutcome(cacheType, "oversize_skipped");
            log.warn("action=alert_cache_write_skipped cacheType={} reason=value_too_large sizeBytes={}",
                    cacheType, sizeBytes);
            return;
        }
        redis.opsForValue().set(key, json, CACHE_TTL);
        recordOutcome(cacheType, "stored");
    }

    private void deleteInvalidEntry(String key, String cacheType) {
        log.warn("action=alert_cache_entry_invalid cacheType={}", cacheType);
        try {
            redis.delete(key);
        } catch (DataAccessException ex) {
            log.warn("action=alert_cache_delete_failed cacheType={} error={}",
                    cacheType, ex.getClass().getSimpleName());
        }
    }

    private void recordOutcome(String cacheType, String result) {
        Observation.createNotStarted("triagedeck.alert.cache", observationRegistry)
                .lowCardinalityKeyValue("cache.type", cacheType)
                .lowCardinalityKeyValue("cache.result", result)
                .start()
                .stop();
    }

    private String readGeneration(String key) {
        String value = redis.opsForValue().get(key);
        if (value == null) {
            return "0";
        }
        Long.parseLong(value);
        return value;
    }

    private static boolean isCacheablePage(AlertQuery query, int page, int size) {
        return page >= 0
                && page <= LAST_CACHEABLE_PAGE
                && size == DEFAULT_PAGE_SIZE
                && hasNoFilters(query);
    }

    private static boolean hasNoFilters(AlertQuery query) {
        return query == null
                || (query.severity() == null
                && query.source() == null
                && query.keyword() == null
                && query.lastSeenFrom() == null
                && query.lastSeenTo() == null);
    }

    private static String activePageKey(String generation, AlertQuery query, int page, int size) {
        String normalized = query == null ? "severity=&source=&keyword=&from=&to="
                : "severity=" + query.severity()
                + "&source=" + query.source()
                + "&keyword=" + query.keyword()
                + "&from=" + query.lastSeenFrom()
                + "&to=" + query.lastSeenTo();
        return PREFIX + "active:list:" + generation + ":"
                + sha256(normalized + "&page=" + page + "&size=" + size);
    }

    private static String activeDetailGenerationKey(UUID alertId) {
        return PREFIX + "active:detail:generation:" + alertId;
    }

    private static String activeDetailKey(UUID alertId, String generation) {
        return PREFIX + "active:detail:" + alertId + ":" + generation;
    }

    private static String sha256(String value) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256")
                    .digest(value.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException("SHA-256 is unavailable", ex);
        }
    }

    public record PageLookup(boolean cacheable, String generation, Optional<AlertSlice> cached) {
        private static PageLookup bypass() {
            return new PageLookup(false, "0", Optional.empty());
        }

        private static PageLookup miss(String generation) {
            return new PageLookup(true, generation, Optional.empty());
        }

        private static PageLookup hit(String generation, AlertSlice value) {
            return new PageLookup(true, generation, Optional.of(value));
        }
    }

    public record DetailLookup(boolean cacheable, String generation, Optional<AlertDetail> cached) {
        private static DetailLookup bypass() {
            return new DetailLookup(false, "0", Optional.empty());
        }

        private static DetailLookup miss(String generation) {
            return new DetailLookup(true, generation, Optional.empty());
        }

        private static DetailLookup hit(String generation, AlertDetail value) {
            return new DetailLookup(true, generation, Optional.of(value));
        }
    }
}
