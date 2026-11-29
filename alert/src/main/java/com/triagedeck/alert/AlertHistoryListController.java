package com.triagedeck.alert.api;

import com.triagedeck.alert.repo.AlertHistoryRepository;
import com.triagedeck.platform.security.RequirePermission;
import com.triagedeck.platform.trace.TraceIds;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.time.Instant;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeParseException;
import java.util.*;

@RestController
public class AlertHistoryListController {

    private final AlertHistoryRepository historyRepo;
    private final TraceIds traceIds;

    public AlertHistoryListController(AlertHistoryRepository historyRepo, TraceIds traceIds) {
        this.historyRepo = historyRepo;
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

        // Build where conditions
        Map<String, Object> params = new HashMap<>();
        StringBuilder where = new StringBuilder("WHERE 1=1 ");

        if (severity != null) {
            where.append("AND severity = :severity ");
            params.put("severity", severity);
        }
        if (source != null) {
            where.append("AND source = :source ");
            params.put("source", source);
        }
        if (clearedBy != null) {
            where.append("AND cleared_by = :clearedBy ");
            params.put("clearedBy", clearedBy);
        }
        if (keyword != null) {
            where.append("AND message LIKE :keyword ");
            params.put("keyword", "%" + keyword + "%");
        }
        // from/to 作用于 clearedAt。必须解析为时间类型再绑定：
        // 直接把字符串绑定到 timestamptz 列会触发 PostgreSQL 类型错误
        // （operator does not exist: timestamp with time zone >= character varying → 500）。
        OffsetDateTime fromDt = null;
        OffsetDateTime toDt = null;
        try {
            if (from != null) fromDt = parseInstantTolerant(from);
            if (to != null) toDt = parseInstantTolerant(to);
        } catch (DateTimeParseException e) {
            return ResponseEntity.badRequest().body(new AlertApiError(
                    "VALIDATION_FAILED",
                    "时间格式不合法，应为 ISO-8601（如 2026-11-26T14:45:00Z）",
                    traceIds.current()));
        }
        if (fromDt != null) {
            where.append("AND cleared_at >= :from ");
            params.put("from", fromDt);
        }
        if (toDt != null) {
            where.append("AND cleared_at <= :to ");
            params.put("to", toDt);
        }

        // Count query - repository 负责拼接 SELECT COUNT(*)
        String countSql = where.toString();
        long total = historyRepo.getCount(countSql, params);

        // Data query with pagination
        int offset = page * size;
        String dataSql = "SELECT id, severity, source, type, resource_id, event_code, "
                + "message, first_seen_at, last_seen_at, occurrence_count, fingerprint, "
                + "cleared_at, cleared_by, cleared_reason, clear_mode "
                + "FROM alerts_history " + where
                + "ORDER BY cleared_at DESC, id DESC "
                + "LIMIT :size OFFSET :offset";

        params.put("size", size);
        params.put("offset", offset);

        List<Map<String, Object>> rows = historyRepo.query(dataSql, params);

        List<AlertHistoryView> items = new ArrayList<>();
        for (Map<String, Object> row : rows) {
            items.add(mapToAlertHistoryView(row));
        }

        AlertHistoryPage result = new AlertHistoryPage(items, total, page, size);
        return ResponseEntity.ok(result);
    }

    private AlertHistoryView mapToAlertHistoryView(Map<String, Object> row) {
        return AlertHistoryView.builder()
                .id(UUID.fromString(row.get("id").toString()))
                .severity(com.triagedeck.alert.domain.Severity.valueOf(row.get("severity").toString()))
                .source(row.get("source").toString())
                .type(row.get("type").toString())
                .resourceId(row.get("resource_id").toString())
                .eventCode(row.get("event_code").toString())
                .message(row.get("message").toString())
                .firstSeenAt(((java.sql.Timestamp) row.get("first_seen_at")).toInstant())
                .lastSeenAt(((java.sql.Timestamp) row.get("last_seen_at")).toInstant())
                .occurrenceCount(((Number) row.get("occurrence_count")).longValue())
                .fingerprint(row.get("fingerprint").toString())
                .clearedAt(((java.sql.Timestamp) row.get("cleared_at")).toInstant())
                .clearedBy(row.get("cleared_by").toString())
                .clearedReason(row.get("cleared_reason") != null ? row.get("cleared_reason").toString() : null)
                .clearMode(row.get("clear_mode").toString())
                .build();
    }

    /**
     * 容错解析时间入参，统一转 UTC：
     * 1) 带偏移量/带 Z 的 ISO-8601（OffsetDateTime）；
     * 2) 仅带 Z 的 Instant；
     * 3) datetime-local（无时区，按 UTC 处理）。
     * 非法输入抛 {@link DateTimeParseException}，由调用方转 400。
     */
    static OffsetDateTime parseInstantTolerant(String value) {
        String v = value.trim();
        try {
            return OffsetDateTime.parse(v);
        } catch (DateTimeParseException ignored) {
            try {
                return Instant.parse(v).atOffset(ZoneOffset.UTC);
            } catch (DateTimeParseException ignored2) {
                return LocalDateTime.parse(v).atOffset(ZoneOffset.UTC);
            }
        }
    }
}