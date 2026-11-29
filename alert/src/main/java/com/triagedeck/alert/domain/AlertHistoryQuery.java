package com.triagedeck.alert.domain;

import java.time.Instant;

/** 历史告警查询条件（只读）。from/to 作用于 clearedAt。 */
public record AlertHistoryQuery(
        Severity severity,
        String source,
        String clearedBy,
        String keyword,
        Instant clearedAtFrom,
        Instant clearedAtTo) {
}
