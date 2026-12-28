package com.triagedeck.invest.market;

import java.time.DayOfWeek;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;

public final class TradingSession {

    public static final ZoneId ZONE = ZoneId.of("Asia/Shanghai");

    private TradingSession() {
    }

    public static boolean isTradingTime(ZonedDateTime time) {
        ZonedDateTime local = time.withZoneSameInstant(ZONE);
        DayOfWeek day = local.getDayOfWeek();
        if (day == DayOfWeek.SATURDAY || day == DayOfWeek.SUNDAY) {
            return false;
        }
        LocalTime t = local.toLocalTime();
        return (!t.isBefore(LocalTime.of(9, 15)) && !t.isAfter(LocalTime.of(11, 30)))
                || (!t.isBefore(LocalTime.of(13, 0)) && !t.isAfter(LocalTime.of(15, 0)));
    }
}
