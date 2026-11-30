package com.triagedeck.alert.service;

import com.triagedeck.alert.domain.AlertHistoryQuery;
import com.triagedeck.alert.domain.AlertHistoryRow;
import com.triagedeck.alert.domain.AlertHistorySlice;
import com.triagedeck.alert.repo.AlertHistoryRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

/**
 * 历史告警查询（openapi #2 {@code GET /api/alerts/history}）。
 * 服务端固定排序与分页，size 超过 100 夹取为 100（I-AL-6）。
 */
@Service
public class AlertHistoryService {

    private static final int MAX_PAGE_SIZE = 100;

    private final AlertHistoryRepository repository;

    public AlertHistoryService(AlertHistoryRepository repository) {
        this.repository = repository;
    }

    @Transactional(readOnly = true)
    public AlertHistorySlice findHistory(AlertHistoryQuery query, int page, int size) {
        int safePage = Math.max(page, 0);
        int safeSize = Math.min(Math.max(size, 1), MAX_PAGE_SIZE);
        long total = repository.count(query);
        List<AlertHistoryRow> rows = repository.find(query, safeSize, safePage * safeSize);
        return new AlertHistorySlice(rows, total);
    }
}
