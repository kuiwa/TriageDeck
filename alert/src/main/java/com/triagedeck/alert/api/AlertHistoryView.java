package com.triagedeck.alert.api;

import com.triagedeck.alert.domain.AlertHistoryRow;
import com.triagedeck.alert.domain.Severity;
import java.time.Instant;
import java.util.UUID;

/** 历史告警列表项（openapi #2）= AlertView + clearedAt/clearedBy/clearedReason/clearMode。 */
public record AlertHistoryView(
        UUID id,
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
        Instant clearedAt,
        String clearedBy,
        String clearedReason,
        String clearMode) {

    /** domain 行 → 对外视图。 */
    public static AlertHistoryView from(AlertHistoryRow row) {
        return new AlertHistoryView(
                row.id(), row.severity(), row.source(), row.type(), row.resourceId(),
                row.eventCode(), row.message(), row.firstSeenAt(), row.lastSeenAt(),
                row.occurrenceCount(), row.fingerprint(),
                row.clearedAt(), row.clearedBy(), row.clearedReason(), row.clearMode());
    }
}
