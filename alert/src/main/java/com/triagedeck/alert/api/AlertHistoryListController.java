package com.triagedeck.alert.api;

import com.triagedeck.platform.error.ApiError;
import com.triagedeck.platform.i18n.Messages;

import com.triagedeck.alert.domain.AlertHistoryQuery;
import com.triagedeck.alert.domain.AlertHistorySlice;
import com.triagedeck.alert.domain.Severity;
import com.triagedeck.alert.service.AlertHistoryService;
import com.triagedeck.platform.security.RequirePermission;
import com.triagedeck.platform.trace.TraceIds;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeParseException;
import java.util.Collections;
import java.util.List;

/**
 * 历史告警列表（openapi #2 {@code GET /api/alerts/history}）。
 * 只做 HTTP 参数 → 查询条件的转换；SQL 与分页在 repo/service。
 */
@RestController
public class AlertHistoryListController {

    private final AlertHistoryService historyService;
    private final TraceIds traceIds;

    public AlertHistoryListController(AlertHistoryService historyService, TraceIds traceIds) {
        this.historyService = historyService;
        this.traceIds = traceIds;
    }

    @GetMapping("/api/alerts/history")
    @RequirePermission(obj = "alert", act = "read")
    public ResponseEntity<Object> history(
            @RequestParam(required = false, defaultValue = "0") int page,
            @RequestParam(required = false, defaultValue = "20") int size,
            @RequestParam(required = false) String severity,
            @RequestParam(required = false) String source,
            @RequestParam(required = false) String clearedBy,
            @RequestParam(required = false) String keyword,
            @RequestParam(required = false) String from,
            @RequestParam(required = false) String to) {

        // Clip size to max 100 per §0.2 & §1.6
        if (size > 100) {
            size = 100;
        }
        if (size < 1) {
            return ResponseEntity.badRequest()
                    .body(new AlertHistoryPage(Collections.emptyList(), 0, page, 0));
        }

        AlertHistoryQuery query;
        try {
            Instant fromInstant = (from == null || from.isBlank()) ? null : parseInstantTolerant(from).toInstant();
            Instant toInstant = (to == null || to.isBlank()) ? null : parseInstantTolerant(to).toInstant();
            query = new AlertHistoryQuery(
                    parseSeverity(severity),
                    blankToNull(source),
                    blankToNull(clearedBy),
                    blankToNull(keyword),
                    fromInstant,
                    toInstant);
        } catch (DateTimeParseException e) {
            return ResponseEntity.badRequest().body(new ApiError(
                    "VALIDATION_FAILED",
                    Messages.get("error.timeInvalid", "2026-11-26T14:45:00Z"),
                    traceIds.current()));
        } catch (IllegalArgumentException e) {
            return ResponseEntity.badRequest().body(new ApiError(
                    "VALIDATION_FAILED",
                    Messages.get("error.severityInvalid"),
                    traceIds.current()));
        }

        AlertHistorySlice slice = historyService.findHistory(query, page, size);
        List<AlertHistoryView> items = slice.rows().stream().map(AlertHistoryView::from).toList();
        return ResponseEntity.ok(new AlertHistoryPage(items, slice.total(), page, size));
    }

    private static Severity parseSeverity(String severity) {
        if (severity == null || severity.isBlank()) {
            return null;
        }
        return Severity.valueOf(severity.trim());
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value;
    }

    /**
     * 容错解析时间入参，统一转 UTC：
     * 1) 带偏移量/带 Z 的 ISO-8601（OffsetDateTime）；
     * 2) 仅带 Z 的 Instant；
     * 3) datetime-local（无时区，按 UTC 处理）。
     * 非法输入抛 {@link DateTimeParseException}，由调用方转 400。
     */
    static OffsetDateTime parseInstantTolerant(String value) {
        return IsoInput.toInstant(value).atOffset(ZoneOffset.UTC);
    }
}
