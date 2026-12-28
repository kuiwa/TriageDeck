package com.triagedeck.invest.market;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.Test;

import com.triagedeck.invest.config.InvestProperties;
import com.triagedeck.invest.provider.Instrument;
import com.triagedeck.invest.provider.Quote;
import com.triagedeck.invest.provider.QuoteProvider;
import com.triagedeck.invest.repo.MarketRepository;

class QuoteCollectorTest {

    @Test
    void should_fallback_and_circuit_break_failed_provider() {
        InvestProperties properties = new InvestProperties();
        properties.getQuote().setProviderOrder(List.of("bad", "good"));
        properties.getQuote().setCacheTtl(Duration.ZERO);
        properties.getQuote().setProviderDownSeconds(300);

        AtomicInteger badCalls = new AtomicInteger();
        QuoteProvider bad = new QuoteProvider() {
            @Override
            public String name() {
                return "bad";
            }

            @Override
            public List<Instrument> search(String keyword) {
                return List.of();
            }

            @Override
            public List<Quote> batchQuotes(List<String> symbols) {
                badCalls.incrementAndGet();
                throw new IllegalStateException("upstream timeout");
            }
        };
        QuoteProvider good = new QuoteProvider() {
            @Override
            public String name() {
                return "good";
            }

            @Override
            public List<Instrument> search(String keyword) {
                return List.of();
            }

            @Override
            public List<Quote> batchQuotes(List<String> symbols) {
                return symbols.stream().map(symbol -> new Quote(symbol, "测试", "STOCK",
                        new BigDecimal("10"), new BigDecimal("9.5"), new BigDecimal("9.6"),
                        new BigDecimal("10.1"), new BigDecimal("9.5"), new BigDecimal("0.5"),
                        new BigDecimal("5.26"), BigDecimal.ZERO, BigDecimal.ZERO, Instant.now(),
                        "good", false)).toList();
            }
        };
        QuoteCollector collector = new QuoteCollector(properties, List.of(bad, good), new MarketRepository(null));

        List<Quote> first = collector.quotes(List.of("sh600000"));
        assertThat(first).hasSize(1);
        assertThat(first.get(0).source()).isEqualTo("good");
        assertThat(badCalls).hasValue(1);

        List<Quote> second = collector.quotes(List.of("sh600001"));
        assertThat(second).hasSize(1);
        assertThat(second.get(0).source()).isEqualTo("good");
        assertThat(badCalls).hasValue(1);
    }
}
