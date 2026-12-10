package com.triagedeck.site.service;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.concurrent.ConcurrentHashMap;

import org.springframework.stereotype.Component;

/**
 * 留言限流：同一 subject 10 秒内最多 1 条、滚动 1 小时最多 30 条。
 * <p>
 * 单实例内存实现；重启清零，多实例部署时需改用共享存储（见 ADR-0035）。
 */
@Component
public class GuestbookRateLimiter {

    static final Duration MIN_INTERVAL = Duration.ofSeconds(10);
    static final Duration WINDOW = Duration.ofHours(1);
    static final int MAX_PER_WINDOW = 30;

    private final Clock clock;
    private final ConcurrentHashMap<String, Deque<Instant>> posts = new ConcurrentHashMap<>();

    public GuestbookRateLimiter() {
        this(Clock.systemUTC());
    }

    GuestbookRateLimiter(Clock clock) {
        this.clock = clock;
    }

    public boolean tryAcquire(String subject) {
        String key = subject == null || subject.isBlank() ? "unknown" : subject;
        Instant now = clock.instant();
        Deque<Instant> times = posts.computeIfAbsent(key, ignored -> new ArrayDeque<>());
        synchronized (times) {
            Instant cutoff = now.minus(WINDOW);
            while (!times.isEmpty() && times.peekFirst().isBefore(cutoff)) {
                times.removeFirst();
            }
            Instant last = times.peekLast();
            if (last != null && Duration.between(last, now).compareTo(MIN_INTERVAL) < 0) {
                return false;
            }
            if (times.size() >= MAX_PER_WINDOW) {
                return false;
            }
            times.addLast(now);
            return true;
        }
    }
}
