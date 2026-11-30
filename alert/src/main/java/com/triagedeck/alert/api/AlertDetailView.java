package com.triagedeck.alert.api;

import com.triagedeck.alert.domain.AlertDetail;
import com.triagedeck.alert.domain.MergeFields;
import com.triagedeck.alert.domain.Severity;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * 告警详情视图（对应 openapi {@code AlertDetailView}）。
 * 活动/历史通用；含 mergeFields/mergeRule/latestPayload/events/cleared。
 */
public record AlertDetailView(
        UUID id,
        String status, // ACTIVE | CLEARED
        Severity severity,
        String source,
        String type,
        String resourceId,
        String eventCode,
        String message,
        Instant firstSeenAt,
        Instant lastSeenAt,
        long occurrenceCount,
        String fingerprint,
        MergeFields mergeFields,
        String mergeRule,
        Object latestPayload,
        List<AlertEventView> events,
        ClearedInfo cleared // null when still active
) {

    /** domain 详情 → 对外视图。 */
    public static AlertDetailView from(AlertDetail detail) {
        List<AlertEventView> events = detail.events() == null
                ? List.of()
                : detail.events().stream().map(AlertEventView::from).toList();
        ClearedInfo cleared = detail.cleared() == null
                ? null
                : new ClearedInfo(
                        detail.cleared().clearedAt(),
                        detail.cleared().clearedBy(),
                        detail.cleared().clearedReason(),
                        detail.cleared().clearMode());
        return new AlertDetailView(
                detail.id(), detail.status(), detail.severity(), detail.source(), detail.type(),
                detail.resourceId(), detail.eventCode(), detail.message(),
                detail.firstSeenAt(), detail.lastSeenAt(), detail.occurrenceCount(),
                detail.fingerprint(), detail.mergeFields(), detail.mergeRule(),
                detail.latestPayload(), events, cleared);
    }
}
