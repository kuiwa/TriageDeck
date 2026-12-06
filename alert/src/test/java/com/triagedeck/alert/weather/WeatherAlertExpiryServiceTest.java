package com.triagedeck.alert.weather;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.Test;

import com.triagedeck.alert.domain.AlertRow;
import com.triagedeck.alert.domain.Severity;
import com.triagedeck.alert.repo.AlertActiveRepository;
import com.triagedeck.alert.service.AlertClearService;

class WeatherAlertExpiryServiceTest {

    private final AlertActiveRepository activeRepository = mock(AlertActiveRepository.class);
    private final AlertClearService clearService = mock(AlertClearService.class);
    private final WeatherAlertExpiryService service =
            new WeatherAlertExpiryService(activeRepository, clearService, "Asia/Shanghai");

    @Test
    void should_system_clear_daily_alerts_before_today() {
        UUID alertId = UUID.randomUUID();
        AlertRow expired = new AlertRow(alertId, Severity.HIGH, "OPEN_METEO", "WEATHER", "chengdu",
                "WEATHER_DAILY_20261205", "天气日报", LocalDate.of(2026, 12, 5).atStartOfDay()
                        .atZone(java.time.ZoneId.of("Asia/Shanghai")).toInstant(),
                LocalDate.of(2026, 12, 5).atStartOfDay().atZone(java.time.ZoneId.of("Asia/Shanghai")).toInstant(),
                2, "fingerprint");
        when(activeRepository.findWeatherDailyBefore("WEATHER_DAILY_20261206")).thenReturn(List.of(expired));

        service.expireBefore(LocalDate.of(2026, 12, 6));

        verify(clearService).clear(alertId, "天气日报已过期（WEATHER_DAILY_20261205）", "SYSTEM");
    }
}
