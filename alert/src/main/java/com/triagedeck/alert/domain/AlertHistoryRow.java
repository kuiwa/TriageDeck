package com.triagedeck.alert.domain;

import java.time.Instant;
import java.util.UUID;

/** {@code alerts_history} 的一行（repo 层输出，不直接序列化给前端）。 */
public record AlertHistoryRow(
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
}
