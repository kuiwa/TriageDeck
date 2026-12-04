package com.triagedeck.alert.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.triagedeck.alert.domain.AlertDetail;
import com.triagedeck.alert.domain.MergeFields;
import com.triagedeck.alert.domain.Severity;
import com.triagedeck.alert.repo.AlertEventRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class AlertDetailServiceCacheTest {

    @Mock
    private NamedParameterJdbcTemplate jdbc;

    @Mock
    private AlertEventRepository eventRepository;

    @Mock
    private AlertReadCache readCache;

    @Test
    void should_return_cached_active_detail_when_cache_hits() {
        UUID id = UUID.randomUUID();
        Instant now = Instant.parse("2026-12-04T00:00:00Z");
        AlertDetail cached = new AlertDetail(
                id, "ACTIVE", Severity.HIGH, "source", "type", "resource", "code", "message",
                now, now, 2, "fingerprint",
                new MergeFields("source", "type", "resource", "code"),
                "fingerprint", Map.of(), List.of(), null);
        when(readCache.lookupActiveDetail(id)).thenReturn(
                new AlertReadCache.DetailLookup(true, "0", Optional.of(cached)));
        AlertDetailService service = new AlertDetailService(
                jdbc, eventRepository, new ObjectMapper().findAndRegisterModules(), readCache);

        Optional<AlertDetail> result = service.findDetail(id);

        assertEquals(Optional.of(cached), result);
        verifyNoInteractions(jdbc, eventRepository);
    }
}
