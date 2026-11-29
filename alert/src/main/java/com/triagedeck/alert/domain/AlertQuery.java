package com.triagedeck.alert.domain;

import java.time.Instant;

/** 活动告警查询条件（只读）。from/to 作用于 lastSeenAt。 */
public record AlertQuery(
        Severity severity,
        String source,
        String keyword,
        Instant lastSeenFrom,
        Instant lastSeenTo) {
}
