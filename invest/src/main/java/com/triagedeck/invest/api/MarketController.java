package com.triagedeck.invest.api;

import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.triagedeck.invest.domain.InvestException;
import com.triagedeck.invest.domain.InvestRecords;
import com.triagedeck.invest.market.InstrumentCatalog;
import com.triagedeck.invest.market.QuoteCollector;
import com.triagedeck.invest.market.Symbols;
import com.triagedeck.invest.service.HistorySyncService;
import com.triagedeck.invest.provider.Instrument;
import com.triagedeck.invest.provider.Quote;
import com.triagedeck.platform.security.RequirePermission;

@RestController
@RequestMapping("/api/invest")
public class MarketController {

    private final QuoteCollector quoteCollector;
    private final HistorySyncService historySyncService;

    public MarketController(QuoteCollector quoteCollector, HistorySyncService historySyncService) {
        this.quoteCollector = quoteCollector;
        this.historySyncService = historySyncService;
    }

    @PostMapping("/instruments/{symbol}/sync-history")
    @RequirePermission(obj = "invest", act = "write")
    public InvestViews.HistorySyncView syncHistory(@PathVariable String symbol) {
        historySyncService.requestSync(symbol);
        return toSyncView(historySyncService.status(symbol));
    }

    @GetMapping("/instruments/{symbol}/sync-status")
    @RequirePermission(obj = "invest", act = "read")
    public InvestViews.HistorySyncView syncStatus(@PathVariable String symbol) {
        return toSyncView(historySyncService.status(symbol));
    }

    @GetMapping("/instruments/{symbol}/snapshot")
    @RequirePermission(obj = "invest", act = "read")
    public InvestViews.SnapshotView snapshot(@PathVariable String symbol) {
        return historySyncService.snapshot(symbol);
    }

    private static InvestViews.HistorySyncView toSyncView(com.triagedeck.invest.domain.InvestRecords.HistorySync sync) {
        if (sync == null) {
            return null;
        }
        return new InvestViews.HistorySyncView(sync.symbol(), sync.status(), sync.years(),
                sync.qfqBars(), sync.rawBars(), sync.earliestDate(), sync.latestDate(),
                sync.lastError(), sync.requestedAt(), sync.startedAt(), sync.finishedAt());
    }

    @GetMapping("/instruments/search")
    @RequirePermission(obj = "invest", act = "read")
    public List<InvestViews.InstrumentView> search(@RequestParam(value = "keyword", required = false) String keyword) {
        return quoteCollector.search(keyword == null ? "" : keyword).stream().map(MarketController::toView).toList();
    }

    @GetMapping("/quotes")
    @RequirePermission(obj = "invest", act = "read")
    public List<InvestViews.QuoteView> quotes(@RequestParam("symbols") String symbols) {
        List<String> list = new ArrayList<>();
        for (String item : symbols.split(",")) {
            if (!item.isBlank()) {
                list.add(item.trim());
            }
        }
        if (list.isEmpty()) {
            return List.of();
        }
        return quoteCollector.quotes(list).stream().map(MarketController::toQuote).toList();
    }

    @GetMapping("/history")
    @RequirePermission(obj = "invest", act = "read")
    public InvestViews.HistoryView history(@RequestParam("symbol") String rawSymbol,
                                           @RequestParam(value = "period", defaultValue = "daily") String period,
                                           @RequestParam(value = "from", required = false) String from,
                                           @RequestParam(value = "to", required = false) String to) {
        String symbol = Symbols.normalize(rawSymbol);
        String normalizedPeriod = period == null ? "daily" : period.trim().toLowerCase();
        if ("daily".equals(normalizedPeriod)) {
            LocalDate start = parseDate(from);
            LocalDate end = parseDate(to);
            List<InvestRecords.DailyBar> bars = quoteCollector.dailyHistory(symbol, start, end);
            List<InvestViews.BarView> views = bars.stream().map(b -> new InvestViews.BarView(
                    b.tradeDate().toString(), b.open(), b.high(), b.low(), b.close(), b.volume(),
                    b.amount(), b.changePct())).toList();
            LocalDate last = bars.isEmpty() ? null : bars.get(bars.size() - 1).tradeDate();
            return new InvestViews.HistoryView(symbol, "daily", last, views);
        }
        if ("minute1".equals(normalizedPeriod) || "minute5".equals(normalizedPeriod)) {
            String minutePeriod = "minute5".equals(normalizedPeriod) ? "5" : "1";
            Instant start = parseInstant(from);
            Instant end = parseInstant(to);
            List<InvestRecords.MinuteBar> bars = quoteCollector.minuteHistory(symbol, minutePeriod, start, end);
            List<InvestViews.BarView> views = bars.stream().map(b -> new InvestViews.BarView(
                    b.tradeTime().toString(), b.open(), b.high(), b.low(), b.close(), b.volume(),
                    b.amount(), null)).toList();
            return new InvestViews.HistoryView(symbol, normalizedPeriod, null, views);
        }
        throw InvestException.validation("period 仅支持 daily / minute1 / minute5");
    }

    private static InvestViews.InstrumentView toView(Instrument item) {
        return new InvestViews.InstrumentView(item.symbol(), item.name(), item.type(), item.exchange());
    }

    private static InvestViews.QuoteView toQuote(Quote q) {
        return new InvestViews.QuoteView(q.symbol(), q.name(), q.type(), q.price(), q.prevClose(), q.open(),
                q.high(), q.low(), q.change(), q.changePct(), q.volume(), q.amount(), q.quoteTime(),
                q.source(), q.stale());
    }

    private static LocalDate parseDate(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        try {
            return LocalDate.parse(value.trim());
        } catch (Exception exception) {
            throw InvestException.validation("日期格式应为 yyyy-MM-dd");
        }
    }

    private static Instant parseInstant(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        try {
            return Instant.parse(value.trim());
        } catch (Exception exception) {
            throw InvestException.validation("时间格式应为 ISO-8601 UTC");
        }
    }
}
