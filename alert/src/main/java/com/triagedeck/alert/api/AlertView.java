package com.triagedeck.alert.api;

import com.triagedeck.alert.domain.AlertRow;
import com.triagedeck.alert.domain.Severity;
import java.time.Instant;
import java.util.UUID;

/** 活动告警列表项（openapi #1 / §3.0 AlertView）。 */
public record AlertView(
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
        String fingerprint) {

    /** domain 行 → 对外视图。 */
    public static AlertView from(AlertRow row) {
        return new AlertView(
                row.id(), row.severity(), row.source(), row.type(), row.resourceId(),
                row.eventCode(), row.message(), row.firstSeenAt(), row.lastSeenAt(),
                row.occurrenceCount(), row.fingerprint());
    }
}
