package com.triagedeck.site.service;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;

import org.junit.jupiter.api.Test;

class GuestbookRateLimiterTest {

    private final MutableClock clock = new MutableClock();
    private final GuestbookRateLimiter limiter = new GuestbookRateLimiter(clock);

    @Test
    void should_reject_second_post_within_interval() {
        assertThat(limiter.tryAcquire("a")).isTrue();

        clock.advance(Duration.ofSeconds(9));
        assertThat(limiter.tryAcquire("a")).isFalse();

        clock.advance(Duration.ofSeconds(1));
        assertThat(limiter.tryAcquire("a")).isTrue();
    }

    @Test
    void should_reject_31st_post_within_window_then_allow_after_window() {
        for (int i = 0; i < GuestbookRateLimiter.MAX_PER_WINDOW; i++) {
            assertThat(limiter.tryAcquire("b")).isTrue();
            clock.advance(GuestbookRateLimiter.MIN_INTERVAL);
        }

        assertThat(limiter.tryAcquire("b")).isFalse();

        clock.advance(GuestbookRateLimiter.WINDOW);
        assertThat(limiter.tryAcquire("b")).isTrue();
    }

    @Test
    void should_track_subjects_independently() {
        assertThat(limiter.tryAcquire("a")).isTrue();
        assertThat(limiter.tryAcquire("a")).isFalse();
        assertThat(limiter.tryAcquire("c")).isTrue();
    }

    private static final class MutableClock extends Clock {

        private Instant instant = Instant.parse("2026-12-10T00:00:00Z");

        void advance(Duration duration) {
            instant = instant.plus(duration);
        }

        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return instant;
        }
    }
}
