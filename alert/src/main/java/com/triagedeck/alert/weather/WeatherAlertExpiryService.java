package com.triagedeck.alert.weather;

import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import com.triagedeck.alert.domain.AlertRow;
import com.triagedeck.alert.repo.AlertActiveRepository;
import com.triagedeck.alert.service.AlertClearService;

@Component
public class WeatherAlertExpiryService {

    private static final Logger log = LoggerFactory.getLogger(WeatherAlertExpiryService.class);
    private static final DateTimeFormatter DATE_CODE = DateTimeFormatter.BASIC_ISO_DATE;

    private final AlertActiveRepository activeRepository;
    private final AlertClearService clearService;
    private final ZoneId businessZone;

    public WeatherAlertExpiryService(AlertActiveRepository activeRepository, AlertClearService clearService,
            @Value("${app.business-zone:Asia/Shanghai}") String businessZone) {
        this.activeRepository = activeRepository;
        this.clearService = clearService;
        this.businessZone = ZoneId.of(businessZone);
    }

    @Scheduled(cron = "0 0 0 * * *", zone = "${app.business-zone:Asia/Shanghai}")
    public void expirePreviousDay() {
        expireBefore(LocalDate.now(businessZone));
    }

    void expireBefore(LocalDate today) {
        String currentEventCode = eventCode(today);
        for (AlertRow alert : activeRepository.findWeatherDailyBefore(currentEventCode)) {
            try {
                clearService.clear(alert.id(), "天气日报已过期（" + alert.eventCode() + "）", "SYSTEM");
                log.info("action=weather_daily_expired alertId={} eventCode={}", alert.id(), alert.eventCode());
            } catch (AlertClearService.AlertAlreadyClearedException
                    | AlertClearService.AlertNotFoundException e) {
                log.warn("action=weather_daily_expire_skipped alertId={} error={}",
                        alert.id(), e.getClass().getSimpleName());
            }
        }
    }

    static String eventCode(LocalDate date) {
        return "WEATHER_DAILY_" + DATE_CODE.format(date);
    }
}
