package com.triagedeck.alert.service;

import com.triagedeck.alert.api.AlertFilter;
import com.triagedeck.alert.api.AlertPageView;
import com.triagedeck.alert.api.AlertSeveritySummaryView;
import com.triagedeck.alert.api.AlertView;
import com.triagedeck.alert.api.port.AlertReadPort;
import com.triagedeck.alert.domain.AlertQuery;
import com.triagedeck.alert.domain.AlertSlice;
import com.triagedeck.alert.domain.Severity;
import com.triagedeck.alert.repo.AlertActiveRepository;

import org.springframework.stereotype.Service;

import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
/**
 * {@link AlertReadPort} 的唯一实现：把只读查询映射到 alerts_active。
 * 仅暴露读能力，供 ai / audit 等模块使用。
 */
@Service
public class AlertReadPortImpl implements AlertReadPort {

    private static final int MAX_PAGE_SIZE = 100;

    private final AlertActiveRepository repository;
    private final AlertReadCache readCache;

    public AlertReadPortImpl(AlertActiveRepository repository, AlertReadCache readCache) {
        this.repository = repository;
        this.readCache = readCache;
    }

    @Override
    public AlertView findById(UUID id) {
        return repository.findById(id).map(AlertView::from).orElse(null);
    }

    @Override
    public AlertPageView findAll(AlertFilter filter, int page, int size) {
        int safePage = Math.max(page, 0);
        int safeSize = Math.min(Math.max(size, 1), MAX_PAGE_SIZE);
        AlertQuery query = toQuery(filter);
        AlertReadCache.PageLookup cacheLookup =
                readCache.lookupActivePage(query, safePage, safeSize);
        if (cacheLookup.cached().isPresent()) {
            AlertSlice slice = cacheLookup.cached().get();
            List<AlertView> cachedItems = slice.rows().stream().map(AlertView::from).toList();
            return new AlertPageView(cachedItems, slice.total(), safePage, safeSize);
        }

        AlertSlice slice = repository.findActive(query, safePage, safeSize);
        List<AlertView> items = slice.rows().stream().map(AlertView::from).toList();
        AlertPageView result = new AlertPageView(items, slice.total(), safePage, safeSize);
        readCache.cacheActivePage(cacheLookup, query, safePage, safeSize, slice);
        return result;
    }

    @Override
    public AlertSeveritySummaryView findSeveritySummary() {
        Map<Severity, Long> counts = new EnumMap<>(Severity.class);
        for (Severity s : Severity.values()) {
            counts.put(s, 0L);
        }
        counts.putAll(repository.countBySeverity());
        long total = counts.values().stream().mapToLong(Long::longValue).sum();
        return new AlertSeveritySummaryView(Map.copyOf(counts), total);
    }

    private static AlertQuery toQuery(AlertFilter filter) {
        if (filter == null) {
            return new AlertQuery(null, null, null, null, null);
        }
        return new AlertQuery(
                filter.severity(),
                nullIfBlank(filter.source()),
                nullIfBlank(filter.keyword()),
                filter.occurredAtFrom(),
                filter.occurredAtTo());
    }

    private static String nullIfBlank(String value) {
        return value == null || value.isBlank() ? null : value;
    }
}
