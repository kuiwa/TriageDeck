package com.triagedeck.alert.api;

import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.time.format.DateTimeParseException;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * 历史告警时间入参解析：必须统一为可绑定 timestamptz 的时间类型，
 * 否则原始字符串绑定到 cleared_at 会触发 PostgreSQL 类型错误（500）。
 */
class AlertHistoryControllerTimeParseTest {

    @Test
    void should_parse_full_instant_with_z() {
        assertEquals(
                Instant.parse("2026-11-26T14:45:00Z"),
                AlertHistoryListController.parseInstantTolerant("2026-11-26T14:45:00Z").toInstant());
    }

    @Test
    void should_parse_instant_with_millis_and_z() {
        assertEquals(
                Instant.parse("2026-11-26T14:45:00Z"),
                AlertHistoryListController.parseInstantTolerant("2026-11-26T14:45:00.000Z").toInstant());
    }

    @Test
    void should_parse_datetime_local_as_utc() {
        assertEquals(
                Instant.parse("2026-11-21T05:54:00Z"),
                AlertHistoryListController.parseInstantTolerant("2026-11-21T05:54").toInstant());
    }

    @Test
    void should_parse_offset_datetime() {
        assertEquals(
                Instant.parse("2026-11-20T21:54:00Z"),
                AlertHistoryListController.parseInstantTolerant("2026-11-21T05:54:00+08:00").toInstant());
    }

    @Test
    void should_throw_on_garbage() {
        assertThrows(DateTimeParseException.class,
                () -> AlertHistoryListController.parseInstantTolerant("not-a-time"));
    }
}
