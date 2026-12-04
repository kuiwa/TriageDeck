package com.triagedeck.alert.service;

import com.triagedeck.alert.api.AlertSeveritySummaryView;
import com.triagedeck.alert.api.AlertPageView;
import com.triagedeck.alert.domain.AlertQuery;
import com.triagedeck.alert.domain.AlertSlice;
import com.triagedeck.alert.domain.Severity;
import com.triagedeck.alert.repo.AlertActiveRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class AlertReadPortImplTest {

    @Mock
    private AlertActiveRepository repository;

    @Mock
    private AlertReadCache readCache;

    @InjectMocks
    private AlertReadPortImpl service;

    @Test
    void should_return_all_five_levels_with_zero_for_missing_levels() {
        when(repository.countBySeverity()).thenReturn(Map.of(
                Severity.CRITICAL, 2L,
                Severity.HIGH, 5L));

        AlertSeveritySummaryView view = service.findSeveritySummary();

        assertEquals(2L, view.counts().get(Severity.CRITICAL));
        assertEquals(5L, view.counts().get(Severity.HIGH));
        assertEquals(0L, view.counts().get(Severity.MEDIUM));
        assertEquals(0L, view.counts().get(Severity.LOW));
        assertEquals(0L, view.counts().get(Severity.INFO));
        assertEquals(7L, view.total());
        assertEquals(5, view.counts().size());
    }

    @Test
    void should_return_all_zeros_when_no_active_alerts() {
        when(repository.countBySeverity()).thenReturn(Map.of());

        AlertSeveritySummaryView view = service.findSeveritySummary();

        for (Severity severity : Severity.values()) {
            assertEquals(0L, view.counts().get(severity));
        }
        assertEquals(0L, view.total());
    }

    @Test
    void should_return_cached_default_page_when_cache_hits() {
        AlertSlice cached = new AlertSlice(List.of(), 0);
        when(readCache.lookupActivePage(any(), eq(0), eq(20)))
                .thenReturn(new AlertReadCache.PageLookup(true, "0", Optional.of(cached)));

        AlertPageView result = service.findAll(null, 0, 20);

        assertEquals(new AlertPageView(List.of(), 0, 0, 20), result);
        verify(repository, never()).findActive(any(), anyInt(), anyInt());
    }

    @Test
    void should_query_repository_when_cache_misses() {
        when(readCache.lookupActivePage(any(), eq(0), eq(20)))
                .thenReturn(new AlertReadCache.PageLookup(true, "0", Optional.empty()));
        when(repository.findActive(any(), eq(0), eq(20)))
                .thenReturn(new AlertSlice(List.of(), 0));

        service.findAll(null, 0, 20);

        verify(repository).findActive(any(), eq(0), eq(20));
        verify(readCache).cacheActivePage(
                any(), any(AlertQuery.class), eq(0), eq(20), any());
    }
}