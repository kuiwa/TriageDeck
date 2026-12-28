package com.triagedeck.invest.provider;

import java.math.BigDecimal;
import java.time.Instant;

public record Quote(String symbol, String name, String type, BigDecimal price, BigDecimal prevClose,
                    BigDecimal open, BigDecimal high, BigDecimal low, BigDecimal change,
                    BigDecimal changePct, BigDecimal volume, BigDecimal amount,
                    Instant quoteTime, String source, boolean stale) {

    public Quote withStale(boolean value) {
        return new Quote(symbol, name, type, price, prevClose, open, high, low, change, changePct,
                volume, amount, quoteTime, source, value);
    }
}
