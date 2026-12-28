package com.triagedeck.invest.market;

import java.math.BigDecimal;
import java.time.DayOfWeek;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import com.triagedeck.invest.config.InvestProperties;
import com.triagedeck.invest.domain.InvestException;
import com.triagedeck.invest.domain.InvestRecords;
import com.triagedeck.invest.provider.Instrument;
import com.triagedeck.invest.provider.Quote;
import com.triagedeck.invest.provider.QuoteProvider;
import com.triagedeck.invest.repo.MarketRepository;

/**
 * 行情调度/编排（等价 WeatherCollector）。适配器只负责单数据源请求与解析；
 * 实时价格仅进内存缓存，历史日 K/分时写入 DB 缓存，不逐 tick 落库。
 */
@Component
public class QuoteCollector {

    private static final Logger log = LoggerFactory.getLogger(QuoteCollector.class);

    private final InvestProperties properties;
    private final List<QuoteProvider> orderedProviders;
    private final MarketRepository marketRepository;
    private final Map<String, CacheEntry> cache = new ConcurrentHashMap<>();
    private final Map<String, Instant> providerDownUntil = new ConcurrentHashMap<>();
    private final Object fetchLock = new Object();

    public QuoteCollector(InvestProperties properties, List<QuoteProvider> providers,
                          MarketRepository marketRepository) {
        this.properties = properties;
        this.marketRepository = marketRepository;
        Map<String, QuoteProvider> byName = new LinkedHashMap<>();
        for (QuoteProvider provider : providers) {
            byName.put(provider.name(), provider);
        }
        List<QuoteProvider> ordered = new ArrayList<>();
        for (String name : properties.getQuote().getProviderOrder()) {
            QuoteProvider provider = byName.get(name);
            if (provider != null) {
                ordered.add(provider);
            }
        }
        this.orderedProviders = List.copyOf(ordered);
    }

    public List<Instrument> search(String keyword) {
        Map<String, Instrument> result = new LinkedHashMap<>();
        for (QuoteProvider provider : orderedProviders) {
            try {
                for (Instrument item : provider.search(keyword)) {
                    result.putIfAbsent(item.symbol(), item);
                }
            } catch (Exception exception) {
                log.warn("action=invest_search_failed provider={} error={}",
                        provider.name(), exception.getClass().getSimpleName());
            }
            if (!result.isEmpty() && keyword != null && !keyword.isBlank()) {
                break;
            }
        }
        return List.copyOf(result.values());
    }

    public List<Quote> quotes(Collection<String> rawSymbols) {
        if (rawSymbols == null || rawSymbols.isEmpty()) {
            return List.of();
        }
        List<String> symbols = rawSymbols.stream().filter(s -> s != null && !s.isBlank())
                .map(Symbols::normalize).distinct().toList();
        Instant now = Instant.now();
        Duration ttl = properties.getQuote().getCacheTtl();
        Map<String, Quote> result = new LinkedHashMap<>();
        List<String> missing = new ArrayList<>();
        for (String symbol : symbols) {
            CacheEntry entry = cache.get(symbol);
            if (entry != null && Duration.between(entry.fetchedAt(), now).compareTo(ttl) < 0) {
                result.put(symbol, entry.quote());
            } else {
                missing.add(symbol);
            }
        }
        if (!missing.isEmpty()) {
            synchronized (fetchLock) {
                Instant latest = Instant.now();
                List<String> stillMissing = new ArrayList<>();
                for (String symbol : missing) {
                    // 并发请求（如 portfolio + watchlist 同时到达）复用同一轮抓取结果
                    CacheEntry entry = cache.get(symbol);
                    if (entry != null && Duration.between(entry.fetchedAt(), latest).compareTo(ttl) < 0) {
                        result.put(symbol, entry.quote());
                    } else {
                        stillMissing.add(symbol);
                    }
                }
                Map<String, Quote> fetched = stillMissing.isEmpty()
                        ? Map.of() : fetchFromProviders(stillMissing);
                Instant fetchedAt = Instant.now();
                for (String symbol : stillMissing) {
                    Quote quote = fetched.get(symbol);
                    if (quote != null) {
                        cache.put(symbol, new CacheEntry(quote, fetchedAt));
                        result.put(symbol, quote);
                    } else {
                        CacheEntry stale = cache.get(symbol);
                        if (stale != null) {
                            result.put(symbol, stale.quote().withStale(true));
                        }
                    }
                }
            }
        }
        return symbols.stream().map(result::get).filter(java.util.Objects::nonNull).toList();
    }

    public Quote quote(String symbol) {
        List<Quote> list = quotes(List.of(symbol));
        return list.isEmpty() ? null : list.get(0);
    }

    private Map<String, Quote> fetchFromProviders(List<String> symbols) {
        Map<String, Quote> merged = new LinkedHashMap<>();
        List<String> remaining = new ArrayList<>(symbols);
        Instant now = Instant.now();
        for (QuoteProvider provider : orderedProviders) {
            if (remaining.isEmpty()) {
                break;
            }
            Instant downUntil = providerDownUntil.get(provider.name());
            if (downUntil != null && downUntil.isAfter(now)) {
                continue;
            }
            List<Quote> quotes = List.of();
            try {
                quotes = provider.batchQuotes(remaining);
            } catch (Exception exception) {
                log.warn("action=invest_quote_failed provider={} count={} error={}",
                        provider.name(), remaining.size(), exception.getClass().getSimpleName());
            }
            int before = merged.size();
            for (Quote quote : quotes) {
                if (quote.price() != null && quote.price().signum() > 0) {
                    merged.putIfAbsent(quote.symbol(), quote);
                }
            }
            if (merged.size() == before && !remaining.isEmpty()) {
                // 全部标的未返回：视为数据源不可用，短暂熔断，避免每次请求都等待超时
                providerDownUntil.put(provider.name(),
                        Instant.now().plusSeconds(Math.max(30, properties.getQuote().getProviderDownSeconds())));
                log.warn("action=invest_provider_down provider={} remaining={} downSeconds={}",
                        provider.name(), remaining.size(), properties.getQuote().getProviderDownSeconds());
            } else {
                providerDownUntil.remove(provider.name());
            }
            remaining.removeAll(merged.keySet());
        }
        return merged;
    }

    public List<InvestRecords.DailyBar> dailyHistory(String symbol, LocalDate from, LocalDate to) {
        String normalized = Symbols.normalize(symbol);
        LocalDate today = LocalDate.now(TradingSession.ZONE);
        LocalDate end = to == null || to.isAfter(today) ? today : to;
        LocalDate start = from == null ? end.minusDays(properties.getQuote().getHistoryDays()) : from;
        Integer count = marketRepository.countDaily(normalized);
        LocalDate latest = marketRepository.latestDailyDate(normalized);
        LocalDate lastTradingDay = latestTradingDay(ZonedDateTime.now(TradingSession.ZONE));
        boolean needFetch = count == null || count == 0
                || (latest != null && latest.isBefore(lastTradingDay) && !end.isBefore(lastTradingDay));
        if (needFetch) {
            fetchDailyRange(normalized, start, end);
        }
        return marketRepository.findDaily(normalized, start, end);
    }

    public void backfillDaily(String symbol) {
        String normalized = Symbols.normalize(symbol);
        LocalDate today = LocalDate.now(TradingSession.ZONE);
        LocalDate start = today.minusDays(properties.getQuote().getHistoryDays());
        Integer count = marketRepository.countDaily(normalized);
        if (count == null || count == 0) {
            fetchDailyRange(normalized, start, today);
        }
    }

    private void fetchDailyRange(String symbol, LocalDate from, LocalDate to) {
        for (QuoteProvider provider : orderedProviders) {
            Instant downUntil = providerDownUntil.get(provider.name());
            if (downUntil != null && downUntil.isAfter(Instant.now())) {
                continue;
            }
            try {
                List<InvestRecords.DailyBar> bars = provider.historyDaily(symbol, from, to);
                if (!bars.isEmpty()) {
                    marketRepository.upsertDaily(bars);
                    log.info("action=invest_history_fetched symbol={} provider={} bars={}",
                            symbol, provider.name(), bars.size());
                    return;
                }
            } catch (Exception exception) {
                log.warn("action=invest_history_failed symbol={} provider={} error={}",
                        symbol, provider.name(), exception.getClass().getSimpleName());
                providerDownUntil.put(provider.name(),
                        Instant.now().plusSeconds(Math.max(30, properties.getQuote().getProviderDownSeconds())));
            }
        }
    }

    public List<InvestRecords.MinuteBar> minuteHistory(String symbol, String period, Instant from, Instant to) {
        String normalized = Symbols.normalize(symbol);
        String normalizedPeriod = "5".equals(period) ? "5" : "1";
        Instant now = Instant.now();
        Instant start = from == null ? now.minus(Duration.ofDays(5)) : from;
        Instant end = to == null ? now : to;
        List<InvestRecords.MinuteBar> cached = marketRepository.findMinute(normalized, normalizedPeriod, start, end);
        if (cached.isEmpty()) {
            for (QuoteProvider provider : orderedProviders) {
                try {
                    List<InvestRecords.MinuteBar> bars = provider.historyMinute(normalized, normalizedPeriod);
                    if (!bars.isEmpty()) {
                        marketRepository.upsertMinute(bars);
                        break;
                    }
                } catch (Exception exception) {
                    log.warn("action=invest_minute_failed symbol={} provider={} error={}",
                            symbol, provider.name(), exception.getClass().getSimpleName());
                }
            }
            cached = marketRepository.findMinute(normalized, normalizedPeriod, start, end);
        }
        return cached;
    }

    /** 交易时段定时刷新当前所有用户自选/持仓/规则涉及标的的实时价格。 */
    @Scheduled(fixedDelayString = "${app.invest.quote.poll-interval:5s}")
    public void refreshTracked() {
        if (!properties.getQuote().isEnabled()) {
            return;
        }
        ZonedDateTime now = ZonedDateTime.now(TradingSession.ZONE);
        if (!TradingSession.isTradingTime(now)) {
            return;
        }
        List<String> symbols = marketRepository.trackedSymbols();
        if (symbols.isEmpty()) {
            return;
        }
        try {
            quotes(symbols);
        } catch (Exception exception) {
            log.warn("action=invest_poll_failed error={}", exception.getClass().getSimpleName());
        }
    }

    /** 交易日 15:30 后补齐自选/持仓标的当日日线，并清理过期分时缓存。 */
    @Scheduled(cron = "0 35 15 * * MON-FRI", zone = "Asia/Shanghai")
    public void dailyMaintenance() {
        LocalDate today = LocalDate.now(TradingSession.ZONE);
        LocalDate from = today.minusDays(7);
        for (String symbol : marketRepository.trackedSymbols()) {
            try {
                fetchDailyRange(symbol, from, today);
            } catch (Exception exception) {
                log.warn("action=invest_daily_maintenance_failed symbol={} error={}",
                        symbol, exception.getClass().getSimpleName());
            }
        }
        Instant threshold = Instant.now().minus(Duration.ofDays(properties.getQuote().getMinuteRetentionDays()));
        int removed = marketRepository.deleteMinuteBefore(threshold);
        if (removed > 0) {
            log.info("action=invest_minute_cleanup removed={}", removed);
        }
    }

    public static LocalDate latestTradingDay(ZonedDateTime now) {
        ZonedDateTime local = now.withZoneSameInstant(TradingSession.ZONE);
        LocalDate date = local.toLocalDate();
        if (local.getHour() < 15) {
            date = date.minusDays(1);
        }
        while (date.getDayOfWeek() == DayOfWeek.SATURDAY || date.getDayOfWeek() == DayOfWeek.SUNDAY) {
            date = date.minusDays(1);
        }
        return date;
    }

    public Map<String, BigDecimal> latestPrices(Collection<String> symbols) {
        Map<String, BigDecimal> prices = new LinkedHashMap<>();
        for (Quote quote : quotes(symbols)) {
            prices.put(quote.symbol(), quote.price());
        }
        return prices;
    }

    private record CacheEntry(Quote quote, Instant fetchedAt) {
    }
}
