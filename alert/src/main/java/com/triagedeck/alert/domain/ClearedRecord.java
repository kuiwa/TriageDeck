package com.triagedeck.alert.domain;

import java.time.Instant;

/** 清除记录（未清除时不出现）。 */
public record ClearedRecord(
        Instant clearedAt,
        String clearedBy,
        String clearedReason, // nullable
        String clearMode // MANUAL | SYSTEM
) {
}
