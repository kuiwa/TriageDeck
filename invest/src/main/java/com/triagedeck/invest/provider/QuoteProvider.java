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

    /** 不复权原始日线；数据源不支持时退回前复权。 */
    default List<InvestRecords.DailyBar> historyDailyRaw(String symbol, LocalDate from, LocalDate to) {
        return historyDaily(symbol, from, to);
    }

    default List<InvestRecords.MinuteBar> historyMinute(String symbol, String period) {
        return List.of();
    }
}
