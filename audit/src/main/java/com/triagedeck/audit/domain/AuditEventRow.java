package com.triagedeck.audit.domain;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;

/** {@code audit_event} 的一行（repo 层输出，不直接序列化给前端）。detail 为已解析的 JSON。 */
public record AuditEventRow(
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
        Map<String, Object> detail) {
}
