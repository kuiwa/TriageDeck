package com.triagedeck.invest.provider;

import java.math.BigDecimal;

public interface ValuationProvider {

    String name();

    Valuation fetch(String symbol);

    record Valuation(BigDecimal peTtm, BigDecimal pb, BigDecimal dividendYield, String source) {
    }
}
