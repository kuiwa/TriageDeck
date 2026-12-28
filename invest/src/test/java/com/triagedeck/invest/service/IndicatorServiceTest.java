package com.triagedeck.invest.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.triagedeck.invest.domain.InvestRecords;
import com.triagedeck.invest.repo.MarketRepository;

class IndicatorServiceTest {

    @Test
    void should_compute_long_mid_short_indicators() {
        MarketRepository repo = mock(MarketRepository.class);
        when(repo.findDaily(anyString(), any(), any())).thenReturn(List.of());
        IndicatorService service = new IndicatorService(repo, new ObjectMapper());
        List<InvestRecords.DailyBar> bars = new ArrayList<>();
        LocalDate start = LocalDate.of(2016, 1, 1);
        BigDecimal price = BigDecimal.valueOf(100);
        for (int i = 0; i < 1500; i++) {
            LocalDate date = start.plusDays(i);
            if (date.getDayOfWeek().getValue() >= 6) {
                continue;
            }
            price = price.multiply(BigDecimal.valueOf(1.0003)).setScale(2, java.math.RoundingMode.HALF_UP);
            BigDecimal prev = price.divide(BigDecimal.valueOf(1.0003), 2, java.math.RoundingMode.HALF_UP);
            bars.add(new InvestRecords.DailyBar("sh000300", date, prev, price,
                    prev.multiply(BigDecimal.valueOf(0.997)), price, prev, BigDecimal.valueOf(100000),
                    BigDecimal.ZERO, BigDecimal.ZERO, "test"));
        }
        Map<String, Object> metrics = service.compute("sh000300", bars);
        assertThat(metrics.get("ma20")).isNotNull();
        assertThat(metrics.get("ma250")).isNotNull();
        assertThat(metrics.get("rsi14")).isNotNull();
        assertThat(metrics.get("pctRank5y")).isNotNull();
        assertThat(metrics.get("return1y")).isNotNull();
        assertThat(metrics.get("benchmarkSymbol")).isEqualTo("sh000001");
    }
}
