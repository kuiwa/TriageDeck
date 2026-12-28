package com.triagedeck.invest.service;

import com.triagedeck.invest.api.InvestViews;
import com.triagedeck.invest.provider.Quote;

final class QuoteViews {

    private QuoteViews() {
    }

    static InvestViews.QuoteView of(Quote quote) {
        if (quote == null) {
            return null;
        }
        return new InvestViews.QuoteView(quote.symbol(), quote.name(), quote.type(), quote.price(),
                quote.prevClose(), quote.open(), quote.high(), quote.low(), quote.change(),
                quote.changePct(), quote.volume(), quote.amount(), quote.quoteTime(), quote.source(),
                quote.stale());
    }
}
