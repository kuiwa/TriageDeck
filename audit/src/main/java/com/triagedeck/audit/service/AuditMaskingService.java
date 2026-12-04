package com.triagedeck.audit.service;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import com.triagedeck.audit.domain.AuditDetailSanitizer;
import com.triagedeck.audit.domain.AuditEventRow;

import org.springframework.stereotype.Service;

/**
 * 审计列表的 {@code read_masked} 视图对 {@code clientNet}/{@code traceId} 置 {@code null}，
 * {@code targetId} 截断保留前缀段，{@code detail} 保留白名单键并脱敏敏感值。
 * 复用现有 {@link AuditDetailSanitizer}，不输出契约白名单之外的键。
 */
@Service
public class AuditMaskingService {

    private static final Set<String> DETAIL_KEYS = Set.of(
            "path", "method", "reason", "errorClass", "alert", "messageExcerpt",
            "clientId", "error", "eventType", "requestedObj", "requestedAct", "guardrail");
    private static final Set<String> ALERT_DETAIL_KEYS = Set.of(
            "severity", "source", "type", "resourceId", "eventCode", "occurrenceCount",
            "messageExcerpt");

    private static final int TRUNCATE_LEN = 8;
    private static final String ELLIPSIS = "…";

    public List<AuditEventRow> mask(List<AuditEventRow> rows) {
        if (rows == null || rows.isEmpty()) {
            return List.of();
        }
        return rows.stream()
                .map(this::maskRow)
                .collect(Collectors.toList());
    }

    private AuditEventRow maskRow(AuditEventRow row) {
        return new AuditEventRow(
                row.id(),
                row.occurredAt(),
                row.actor(),
                row.actorType(),
                row.action(),
                row.targetType(),
                maskTargetId(row.targetId()),
                row.outcome(),
                row.source(),
                null,
                null,
                maskDetail(row.detail())
        );
    }

    private String maskTargetId(String targetId) {
        if (targetId == null || targetId.isBlank()) {
            return null;
        }
        int firstSeparator = targetId.indexOf(':');
        if (firstSeparator > 0) {
            int secondSeparator = targetId.indexOf(':', firstSeparator + 1);
            String prefix = secondSeparator > 0
                    ? targetId.substring(0, secondSeparator)
                    : targetId.substring(0, firstSeparator);
            return prefix + ":…";
        }
        return targetId.length() <= TRUNCATE_LEN
                ? ELLIPSIS
                : targetId.substring(0, TRUNCATE_LEN) + ELLIPSIS;
    }

    private Map<String, Object> maskDetail(Map<String, Object> detail) {
        if (detail == null || detail.isEmpty()) {
            return Map.of();
        }
        Map<String, Object> sanitized = AuditDetailSanitizer.sanitize(detail);
        Map<String, Object> result = new LinkedHashMap<>();
        for (String key : DETAIL_KEYS) {
            if (!sanitized.containsKey(key)) {
                continue;
            }
            Object value = sanitized.get(key);
            if ("alert".equals(key) && value instanceof Map<?, ?> alertDetail) {
                result.put(key, maskAlertDetail(alertDetail));
            } else if ("reason".equals(key)) {
                result.put(key, null);
            } else {
                result.put(key, sanitizeValue(value, "messageExcerpt".equals(key) ? 120 : 500));
            }
        }
        return result;
    }

    private Map<String, Object> maskAlertDetail(Map<?, ?> detail) {
        Map<String, Object> sanitized = new LinkedHashMap<>();
        for (Map.Entry<?, ?> entry : detail.entrySet()) {
            if (entry.getKey() instanceof String key && ALERT_DETAIL_KEYS.contains(key)) {
                Object value = "resourceId".equals(key)
                        ? maskIdentifier(entry.getValue())
                        : sanitizeValue(entry.getValue(),
                                "messageExcerpt".equals(key) ? 120 : 500);
                sanitized.put(key, value);
            }
        }
        return sanitized;
    }

    private Object maskIdentifier(Object value) {
        if (!(value instanceof String identifier) || identifier.isBlank()) {
            return value;
        }
        return identifier.length() <= TRUNCATE_LEN
                ? ELLIPSIS
                : identifier.substring(0, TRUNCATE_LEN) + ELLIPSIS;
    }

    private Object sanitizeValue(Object value, int maxLength) {
        if (!(value instanceof String text)) {
            return value;
        }
        String normalized = text.replace("\n", " ").replace("\r", " ");
        return normalized.length() > maxLength ? normalized.substring(0, maxLength) : normalized;
    }
}
