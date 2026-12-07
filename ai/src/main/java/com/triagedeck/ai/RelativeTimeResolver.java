package com.triagedeck.ai;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.Locale;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 相对时间解析（服务端确定性兜底）。
 *
 * <p>用于覆盖/补全大模型对“今天/昨天/前天/最近N天”可能漏抽或算错的 from/to。
 * 一律按业务时区（如 Asia/Shanghai）的自然日计算，输出 UTC {@link Instant}，
 * 与 AI 过滤条件（from/to 为 ISO-8601 UTC）保持一致。</p>
 */
public final class RelativeTimeResolver {

    /**
     * dayScoped=true 表示“某一天”（今天/昨天/前天），{@code day} 为该日期；
     * dayScoped=false 表示“最近 N 天”（区间 [now-N天, now]）。
     */
    public record Range(Instant from, Instant to, boolean dayScoped, LocalDate day) {
    }

    /** 匹配 “最近7天 / 近七天 / 7天” 与 “last/past 7 days / 7 days”。 */
    private static final Pattern RECENT_DAYS = Pattern.compile(
            "(?:最近|近)\\s*(\\d+|[一二三四五六七八九十]+)\\s*几?\\s*天"
            + "|(\\d+)\\s*天"
            + "|(?:last|past)\\s*(\\d+)\\s*days?"
            + "|(\\d+)\\s*days?");

    private RelativeTimeResolver() {
    }

    /**
     * @param question 自然语言问题
     * @param zone     业务时区
     * @param now      当前时间（带时区），测试可注入固定值
     */
    public static Optional<Range> resolve(String question, ZoneId zone, ZonedDateTime now) {
        if (question == null || question.isBlank()) {
            return Optional.empty();
        }
        String q = question.toLowerCase(Locale.ROOT);

        if (containsAny(q, "今天", "今日", "today")) {
            return Optional.of(day(now.toLocalDate(), zone));
        }
        // "day before yesterday" 必须先于 "yesterday" 判断，否则会被后者截胡。
        if (containsAny(q, "前天", "day before yesterday")) {
            return Optional.of(day(now.toLocalDate().minusDays(2), zone));
        }
        if (containsAny(q, "昨天", "昨日", "yesterday")) {
            return Optional.of(day(now.toLocalDate().minusDays(1), zone));
        }

        Matcher m = RECENT_DAYS.matcher(q);
        if (m.find()) {
            String num = m.group(1) != null ? m.group(1)
                    : m.group(2) != null ? m.group(2)
                    : m.group(3) != null ? m.group(3)
                    : m.group(4);
            Integer n = parseNumber(num);
            if (n != null && n >= 1 && n <= 90) {
                Instant to = now.toInstant();
                Instant from = now.minusDays(n).toInstant();
                return Optional.of(new Range(from, to, false, null));
            }
        }
        return Optional.empty();
    }

    private static Range day(LocalDate date, ZoneId zone) {
        Instant from = date.atStartOfDay(zone).toInstant();
        Instant to = date.plusDays(1).atStartOfDay(zone).toInstant().minusMillis(1);
        return new Range(from, to, true, date);
    }

    private static boolean containsAny(String q, String... words) {
        for (String w : words) {
            if (q.contains(w)) {
                return true;
            }
        }
        return false;
    }

    private static Integer parseNumber(String s) {
        if (s == null || s.isEmpty()) {
            return null;
        }
        if (s.chars().allMatch(Character::isDigit)) {
            try {
                return Integer.parseInt(s);
            } catch (NumberFormatException e) {
                return null;
            }
        }
        if (s.length() != 1) {
            return null;
        }
        int idx = "一二三四五六七八九十".indexOf(s.charAt(0));
        return idx < 0 ? null : idx + 1;
    }
}
