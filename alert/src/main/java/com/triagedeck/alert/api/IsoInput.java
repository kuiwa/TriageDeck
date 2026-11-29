package com.triagedeck.alert.api;

import java.time.Instant;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeParseException;

/**
 * ISO-8601 时间入参解析（alert 模块内共用）：
 * 1) 带偏移量或带 Z 的 ISO-8601；2) 仅带 Z 的 Instant；3) datetime-local（无时区，按 UTC 处理）。
 * 非法输入抛 {@link DateTimeParseException}，由调用方转 400。
 */
final class IsoInput {

    private IsoInput() {
    }

    static Instant toInstant(String value) {
        String v = value.trim();
        try {
            return OffsetDateTime.parse(v).toInstant();
        } catch (DateTimeParseException ignored) {
            try {
                return Instant.parse(v);
            } catch (DateTimeParseException ignored2) {
                return LocalDateTime.parse(v).atOffset(ZoneOffset.UTC).toInstant();
            }
        }
    }

    static Instant toInstantOrNull(String value) {
        return value == null || value.isBlank() ? null : toInstant(value);
    }
}
