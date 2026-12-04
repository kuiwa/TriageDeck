package com.triagedeck.audit.api;

import com.triagedeck.audit.domain.AuditEventRow;
import com.triagedeck.audit.domain.AuditDetailSanitizer;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;

/** 审计事件视图（openapi #6 §3.0 AuditEventView）。 */
public record AuditEventView(
        UUID id,
        Instant occurredAt,
        String actor,
        String actorType,
        String action,
        String targetType,
        String targetId,
        String outcome,
        String source,
        String clientNet,
        String traceId,
        Map<String, Object> detail
) {

    /** domain 行 → 对外视图。 */
    public static AuditEventView from(AuditEventRow row) {
        return new AuditEventView(
                row.id(), row.occurredAt(), row.actor(), row.actorType(), row.action(),
                row.targetType(), row.targetId(), row.outcome(), row.source(),
                row.clientNet(), row.traceId(), AuditDetailSanitizer.sanitize(row.detail()));
    }
}
