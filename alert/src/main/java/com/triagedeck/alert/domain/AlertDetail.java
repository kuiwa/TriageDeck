package com.triagedeck.alert.domain;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * 告警详情（domain 聚合视图）：活动/历史通用，含合并键、最新 payload、事件链与清除信息。
 * service 返回该类型，api 层再映射为 {@code AlertDetailView}。
 */
public record AlertDetail(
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
        List<AlertEventRow> events,
        ClearedRecord cleared // null when still active
) {
}
