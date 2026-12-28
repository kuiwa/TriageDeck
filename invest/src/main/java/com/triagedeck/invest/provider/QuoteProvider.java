package com.triagedeck.invest.provider;

import java.time.LocalDate;
import java.util.List;

import com.triagedeck.invest.domain.InvestRecords;

public interface QuoteProvider {

    String name();

    List<Instrument> search(String keyword);

    List<Quote> batchQuotes(List<String> symbols);

    default List<InvestRecords.DailyBar> historyDaily(String symbol, LocalDate from, LocalDate to) {
        return List.of();
    }

    default List<InvestRecords.MinuteBar> historyMinute(String symbol, String period) {
        return List.of();
    }
}
