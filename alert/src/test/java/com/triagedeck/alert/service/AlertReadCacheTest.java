package com.triagedeck.alert.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.triagedeck.alert.domain.AlertDetail;
import com.triagedeck.alert.domain.AlertQuery;
import com.triagedeck.alert.domain.AlertRow;
import com.triagedeck.alert.domain.AlertSlice;
import com.triagedeck.alert.domain.MergeFields;
import com.triagedeck.alert.domain.Severity;
import io.micrometer.observation.ObservationRegistry;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class AlertReadCacheTest {

    @Mock
    private StringRedisTemplate redis;

    @Mock
    private ValueOperations<String, String> values;

    private ObjectMapper objectMapper;

    @BeforeEach
    void setUp() {
        objectMapper = new ObjectMapper().findAndRegisterModules();
    }

    @Test
    void should_bypass_active_page_when_query_has_filters() {
        AlertReadCache cache = cache(true);

        AlertReadCache.PageLookup lookup = cache.lookupActivePage(
                new AlertQuery(Severity.HIGH, null, null, null, null), 0, 20);

        assertFalse(lookup.cacheable());
        assertTrue(lookup.cached().isEmpty());
        verify(redis, never()).opsForValue();
    }

    @Test
    void should_bypass_cache_when_disabled() {
        AlertReadCache cache = cache(false);

        AlertReadCache.PageLookup lookup = cache.lookupActivePage(null, 0, 20);

        assertFalse(lookup.cacheable());
        verify(redis, never()).opsForValue();
    }

    @Test
    void should_bypass_cache_when_redis_read_fails() {
        when(redis.opsForValue()).thenReturn(values);
        when(values.get(anyString())).thenThrow(new DataAccessResourceFailureException("redis unavailable"));
        AlertReadCache cache = cache(true);

        AlertReadCache.PageLookup lookup = cache.lookupActivePage(null, 0, 20);

        assertFalse(lookup.cacheable());
        assertTrue(lookup.cached().isEmpty());
    }

    @Test
    void should_return_cached_active_page_when_cache_hits() throws Exception {
        AlertRow row = new AlertRow(
                UUID.randomUUID(), Severity.HIGH, "source", "type", "resource", "code", "message",
                Instant.parse("2026-12-04T00:00:00Z"),
                Instant.parse("2026-12-04T00:01:00Z"), 2, "fingerprint");
        AlertSlice expected = new AlertSlice(List.of(row), 1);
        String json = objectMapper.writeValueAsString(expected);
        when(redis.opsForValue()).thenReturn(values);
        when(values.get(anyString())).thenReturn("3", json);
        AlertReadCache cache = cache(true);

        AlertReadCache.PageLookup lookup = cache.lookupActivePage(null, 0, 20);

        assertTrue(lookup.cacheable());
        assertEquals(expected, lookup.cached().orElseThrow());
    }

    @Test
    void should_not_cache_page_after_active_list_generation_changes() {
        when(redis.opsForValue()).thenReturn(values);
        when(values.get(anyString())).thenReturn("4");
        AlertReadCache cache = cache(true);
        AlertReadCache.PageLookup lookup =
                new AlertReadCache.PageLookup(true, "3", Optional.empty());

        cache.cacheActivePage(lookup, null, 0, 20, new AlertSlice(List.of(), 0));

        verify(values, never()).set(anyString(), anyString(), any(Duration.class));
    }

    @Test
    void should_cache_page_when_active_list_generation_is_unchanged() {
        when(redis.opsForValue()).thenReturn(values);
        when(values.get(anyString())).thenReturn("4");
        AlertReadCache cache = cache(true);
        AlertReadCache.PageLookup lookup =
                new AlertReadCache.PageLookup(true, "4", Optional.empty());

        cache.cacheActivePage(lookup, null, 0, 20, new AlertSlice(List.of(), 0));

        verify(values).set(anyString(), anyString(), eq(Duration.ofSeconds(10)));
    }

    @Test
    void should_return_cached_active_detail_when_cache_hits() throws Exception {
        Instant now = Instant.parse("2026-12-04T00:00:00Z");
        AlertDetail expected = new AlertDetail(
                UUID.randomUUID(), "ACTIVE", Severity.HIGH, "source", "type", "resource", "code", "message",
                now, now, 2, "fingerprint", new MergeFields("source", "type", "resource", "code"),
                "fingerprint", Map.of(), List.of(), null);
        String json = objectMapper.writeValueAsString(expected);
        when(redis.opsForValue()).thenReturn(values);
        when(values.get(anyString())).thenReturn("7", json);
        AlertReadCache cache = cache(true);

        AlertReadCache.DetailLookup lookup = cache.lookupActiveDetail(expected.id());

        assertTrue(lookup.cacheable());
        assertEquals(expected, lookup.cached().orElseThrow());
    }

    @Test
    void should_not_cache_detail_when_generation_changes() {
        UUID id = UUID.randomUUID();
        when(redis.opsForValue()).thenReturn(values);
        when(values.get(anyString())).thenReturn("8");
        AlertReadCache cache = cache(true);
        AlertReadCache.DetailLookup lookup =
                new AlertReadCache.DetailLookup(true, "7", Optional.empty());
        Instant now = Instant.parse("2026-12-04T00:00:00Z");
        AlertDetail detail = new AlertDetail(
                id, "ACTIVE", Severity.HIGH, "source", "type", "resource", "code", "message",
                now, now, 2, "fingerprint", new MergeFields("source", "type", "resource", "code"),
                "fingerprint", Map.of(), List.of(), null);

        cache.cacheActiveDetail(id, lookup, detail);

        verify(values, never()).set(anyString(), anyString(), any(Duration.class));
    }

    private AlertReadCache cache(boolean enabled) {
        return new AlertReadCache(redis, objectMapper, ObservationRegistry.create(), enabled);
    }
}
