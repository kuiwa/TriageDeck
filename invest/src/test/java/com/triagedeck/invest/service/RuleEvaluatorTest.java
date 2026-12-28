package com.triagedeck.invest.service;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

import org.junit.jupiter.api.Test;

import com.triagedeck.invest.domain.InvestRecords;
import com.triagedeck.invest.provider.Quote;

class RuleEvaluatorTest {

    @Test
    void should_trigger_daily_change_on_absolute_move() {
        InvestRecords.Rule rule = new InvestRecords.Rule(UUID.randomUUID(), "u1", "sh600000",
                "DAILY_CHANGE_PCT", new BigDecimal("5"), true, 60, true, null, Instant.now(), Instant.now());
        Quote quote = quote("10.00", "9.00");
        assertThat(RuleEvaluator.evaluate(rule, quote, null).triggered()).isTrue();
        RuleEvaluator.Result calm = RuleEvaluator.evaluate(rule, quote("10.00", "9.80"), null);
        assertThat(calm.triggered()).isFalse();
    }

    @Test
    void should_trigger_profit_threshold_only_with_position() {
        InvestRecords.Rule rule = new InvestRecords.Rule(UUID.randomUUID(), "u1", "sh600000",
                "PROFIT_PCT_ABOVE", new BigDecimal("10"), true, 60, true, null, Instant.now(), Instant.now());
        Quote quote = new Quote("sh600000", "浦发银行", "STOCK", new BigDecimal("12"), new BigDecimal("11"),
                new BigDecimal("11"), new BigDecimal("12"), new BigDecimal("11"), new BigDecimal("1"),
                new BigDecimal("9"), BigDecimal.ZERO, BigDecimal.ZERO, Instant.now(), "mock", false);
        InvestRecords.Position position = new InvestRecords.Position("sh600000", new BigDecimal("100"),
                new BigDecimal("10"), BigDecimal.ZERO, Instant.now());
        assertThat(RuleEvaluator.evaluate(rule, quote, null).triggered()).isFalse();
        assertThat(RuleEvaluator.evaluate(rule, quote, position).triggered()).isTrue();
    }

    private static Quote quote(String price, String prevClose) {
        BigDecimal p = new BigDecimal(price);
        BigDecimal prev = new BigDecimal(prevClose);
        BigDecimal pct = p.subtract(prev).multiply(BigDecimal.valueOf(100))
                .divide(prev, 2, java.math.RoundingMode.HALF_UP);
        return new Quote("sh600000", "浦发银行", "STOCK", p, prev, prev, p, p, p.subtract(prev), pct,
                BigDecimal.ZERO, BigDecimal.ZERO, Instant.now(), "mock", false);
    }
}
