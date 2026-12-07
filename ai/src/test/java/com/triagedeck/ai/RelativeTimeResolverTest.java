package com.triagedeck.ai;

import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 相对时间兜底解析：按业务时区（Asia/Shanghai）自然日计算，输出 UTC。
 * 固定 now = 2026-11-29T10:00:00+08:00，便于断言。
 */
class RelativeTimeResolverTest {

    private static final ZoneId ZONE = ZoneId.of("Asia/Shanghai");
    private static final ZonedDateTime NOW = ZonedDateTime.of(2026, 11, 29, 10, 0, 0, 0, ZONE);

    @Test
    void should_resolve_yesterday_as_local_day_in_utc() {
        Optional<RelativeTimeResolver.Range> r = RelativeTimeResolver.resolve("昨天有没有发生告警", ZONE, NOW);
        assertTrue(r.isPresent());
        assertTrue(r.get().dayScoped());
        assertEquals(Instant.parse("2026-11-27T16:00:00Z"), r.get().from());
        assertEquals(Instant.parse("2026-11-28T15:59:59.999Z"), r.get().to());
    }

    @Test
    void should_resolve_today() {
        Optional<RelativeTimeResolver.Range> r = RelativeTimeResolver.resolve("今天有哪些告警", ZONE, NOW);
        assertTrue(r.isPresent());
        assertEquals(Instant.parse("2026-11-28T16:00:00Z"), r.get().from());
        assertEquals(Instant.parse("2026-11-29T15:59:59.999Z"), r.get().to());
    }

    @Test
    void should_resolve_recent_days_arabic() {
        Optional<RelativeTimeResolver.Range> r = RelativeTimeResolver.resolve("最近7天的登录记录", ZONE, NOW);
        assertTrue(r.isPresent());
        assertFalse(r.get().dayScoped());
        assertEquals(Instant.parse("2026-11-22T02:00:00Z"), r.get().from());
        assertEquals(Instant.parse("2026-11-29T02:00:00Z"), r.get().to());
    }

    @Test
    void should_resolve_recent_days_chinese_numeral() {
        Optional<RelativeTimeResolver.Range> r = RelativeTimeResolver.resolve("近七天的高级别告警", ZONE, NOW);
        assertTrue(r.isPresent());
        assertEquals(Instant.parse("2026-11-22T02:00:00Z"), r.get().from());
    }

    @Test
    void should_resolve_recent_days_with_ji_typo() {
        Optional<RelativeTimeResolver.Range> r = RelativeTimeResolver.resolve("最近7几天的登录记录", ZONE, NOW);
        assertTrue(r.isPresent());
        assertEquals(Instant.parse("2026-11-22T02:00:00Z"), r.get().from());
    }

    @Test
    void should_return_empty_when_no_relative_time() {
        assertTrue(RelativeTimeResolver.resolve("支付相关的严重告警", ZONE, NOW).isEmpty());
    }

    @Test
    void should_resolve_english_today() {
        Optional<RelativeTimeResolver.Range> r = RelativeTimeResolver.resolve(
                "any alerts today", ZONE, NOW);
        assertTrue(r.isPresent());
        assertEquals(Instant.parse("2026-11-28T16:00:00Z"), r.get().from());
        assertEquals(Instant.parse("2026-11-29T15:59:59.999Z"), r.get().to());
    }

    @Test
    void should_resolve_english_yesterday() {
        Optional<RelativeTimeResolver.Range> r = RelativeTimeResolver.resolve(
                "payment alerts yesterday", ZONE, NOW);
        assertTrue(r.isPresent());
        assertEquals(Instant.parse("2026-11-27T16:00:00Z"), r.get().from());
    }

    @Test
    void should_resolve_english_day_before_yesterday() {
        Optional<RelativeTimeResolver.Range> r = RelativeTimeResolver.resolve(
                "alerts from the day before yesterday", ZONE, NOW);
        assertTrue(r.isPresent());
        assertEquals(Instant.parse("2026-11-26T16:00:00Z"), r.get().from());
    }

    @Test
    void should_resolve_english_last_days() {
        Optional<RelativeTimeResolver.Range> r = RelativeTimeResolver.resolve(
                "high severity alerts in the last 7 days", ZONE, NOW);
        assertTrue(r.isPresent());
        assertFalse(r.get().dayScoped());
        assertEquals(Instant.parse("2026-11-22T02:00:00Z"), r.get().from());
    }

    @Test
    void should_resolve_english_past_days() {
        Optional<RelativeTimeResolver.Range> r = RelativeTimeResolver.resolve(
                "alerts in the past 3 days", ZONE, NOW);
        assertTrue(r.isPresent());
        assertEquals(Instant.parse("2026-11-26T02:00:00Z"), r.get().from());
    }
}
