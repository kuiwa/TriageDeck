package com.triagedeck.invest.provider;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;

import org.springframework.stereotype.Component;

import com.triagedeck.invest.domain.InvestRecords;
import com.triagedeck.invest.market.InstrumentCatalog;
import com.triagedeck.invest.market.Symbols;

/** 离线/测试用确定性行情；仅在企业或测试配置 provider-order 含 mock 时生效。 */
@Component
public class MockQuoteProvider implements QuoteProvider {

    private static final ZoneId ZONE = ZoneId.of("Asia/Shanghai");

    @Override
    public String name() {
        return "mock";
    }

    @Override
    public List<Instrument> search(String keyword) {
        return InstrumentCatalog.search(keyword);
    }

    @Override
    public List<Quote> batchQuotes(List<String> symbols) {
        if (symbols == null) {
            return List.of();
        }
        List<Quote> quotes = new ArrayList<>();
        for (String symbol : symbols) {
            String normalized = Symbols.normalize(symbol);
            BigDecimal base = basePrice(normalized);
            BigDecimal prevClose = base;
            BigDecimal price = base.multiply(BigDecimal.valueOf(1 + (normalized.hashCode() % 41) / 1000.0))
                    .setScale(2, RoundingMode.HALF_UP);
            BigDecimal change = price.subtract(prevClose);
            BigDecimal pct = prevClose.signum() == 0 ? BigDecimal.ZERO
                    : change.multiply(BigDecimal.valueOf(100)).divide(prevClose, 2, RoundingMode.HALF_UP);
            quotes.add(new Quote(normalized, InstrumentCatalog.nameOf(normalized),
                    InstrumentCatalog.typeOf(normalized), price, prevClose, prevClose,
                    price.max(prevClose), price.min(prevClose), change, pct,
                    BigDecimal.valueOf(100000), BigDecimal.valueOf(1000000), Instant.now(), name(), false));
        }
        return quotes;
    }

    @Override
    public List<InvestRecords.DailyBar> historyDaily(String symbol, LocalDate from, LocalDate to) {
        String normalized = Symbols.normalize(symbol);
        List<InvestRecords.DailyBar> bars = new ArrayList<>();
        BigDecimal close = basePrice(normalized);
        LocalDate date = from;
        while (!date.isAfter(to)) {
            DayOfWeek day = date.getDayOfWeek();
            if (day != DayOfWeek.SATURDAY && day != DayOfWeek.SUNDAY) {
                BigDecimal open = close;
                BigDecimal delta = BigDecimal.valueOf(((date.toEpochDay() * 31 + normalized.hashCode()) % 5) - 2)
                        .multiply(BigDecimal.valueOf(0.1));
                BigDecimal next = open.add(delta).max(BigDecimal.ONE).setScale(2, RoundingMode.HALF_UP);
                BigDecimal high = open.max(next).add(BigDecimal.valueOf(0.05));
                BigDecimal low = open.min(next).subtract(BigDecimal.valueOf(0.05)).max(BigDecimal.ONE);
                BigDecimal pct = open.signum() == 0 ? BigDecimal.ZERO
                        : next.subtract(open).multiply(BigDecimal.valueOf(100))
                        .divide(open, 2, RoundingMode.HALF_UP);
                bars.add(new InvestRecords.DailyBar(normalized, date, open, high, low, next, open,
                        BigDecimal.valueOf(100000), BigDecimal.valueOf(1000000), pct, name()));
                close = next;
            }
            date = date.plusDays(1);
        }
        return bars;
    }

    @Override
    public List<InvestRecords.MinuteBar> historyMinute(String symbol, String period) {
        String normalized = Symbols.normalize(symbol);
        LocalDate today = LocalDate.now(ZONE);
        BigDecimal price = basePrice(normalized);
        List<InvestRecords.MinuteBar> bars = new ArrayList<>();
        for (int i = 0; i < 60; i++) {
            Instant time = today.atStartOfDay(ZONE).plusMinutes(9 * 60 + 30 + i * 5L).toInstant();
            bars.add(new InvestRecords.MinuteBar(normalized, period, time, price, price, price, price,
                    BigDecimal.valueOf(1000), BigDecimal.valueOf(10000)));
        }
        return bars;
    }

    private static BigDecimal basePrice(String symbol) {
        int hash = Math.abs(symbol.hashCode());
        return BigDecimal.valueOf(5 + (hash % 500)).setScale(2, RoundingMode.HALF_UP);
    }
}
