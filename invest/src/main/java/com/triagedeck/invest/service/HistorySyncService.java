package com.triagedeck.invest.service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import com.triagedeck.invest.config.InvestProperties;
import com.triagedeck.invest.domain.InvestException;
import com.triagedeck.invest.domain.InvestRecords;
import com.triagedeck.invest.market.Symbols;
import com.triagedeck.invest.market.TradingSession;
import com.triagedeck.invest.provider.QuoteProvider;
import com.triagedeck.invest.provider.ValuationProvider;
import com.triagedeck.invest.repo.MarketRepository;

/** 历史数据同步：回补 10 年日线（RAW + QFQ）、计算指标快照与估值并落库。 */
@Service
public class HistorySyncService {

    private static final Logger log = LoggerFactory.getLogger(HistorySyncService.class);

    private final InvestProperties properties;
    private final MarketRepository marketRepository;
    private final IndicatorService indicatorService;
    private final TaskRunner taskRunner;
    private final List<QuoteProvider> providers;
    private final List<ValuationProvider> valuationProviders;

    public HistorySyncService(InvestProperties properties, MarketRepository marketRepository,
                              IndicatorService indicatorService, TaskRunner taskRunner,
                              List<QuoteProvider> providers, List<ValuationProvider> valuationProviders) {
        this.properties = properties;
        this.marketRepository = marketRepository;
        this.indicatorService = indicatorService;
        this.taskRunner = taskRunner;
        this.providers = orderedProviders(properties, providers);
        this.valuationProviders = valuationProviders;
    }

    private static List<QuoteProvider> orderedProviders(InvestProperties properties, List<QuoteProvider> providers) {
        Map<String, QuoteProvider> byName = new LinkedHashMap<>();
        for (QuoteProvider provider : providers) {
            byName.put(provider.name(), provider);
        }
        java.util.List<QuoteProvider> ordered = new java.util.ArrayList<>();
        for (String name : properties.getQuote().getProviderOrder()) {
            QuoteProvider provider = byName.get(name);
            if (provider != null) {
                ordered.add(provider);
            }
        }
        return java.util.List.copyOf(ordered);
    }

    public com.triagedeck.invest.api.InvestViews.SnapshotView snapshot(String rawSymbol) {
        String symbol = Symbols.normalize(rawSymbol);
        InvestRecords.IndicatorSnapshot indicator = marketRepository.findLatestIndicator(symbol).orElse(null);
        InvestRecords.Valuation valuation = marketRepository.findLatestValuation(symbol).orElse(null);
        return new com.triagedeck.invest.api.InvestViews.SnapshotView(symbol,
                indicator == null ? null : indicator.tradeDate(),
                indicator == null ? "" : indicator.benchmarkSymbol(),
                indicator == null ? "{}" : indicator.metrics(),
                valuation == null ? null : valuation.tradeDate(),
                valuation == null ? null : valuation.peTtm(),
                valuation == null ? null : valuation.pb(),
                valuation == null ? null : valuation.dividendYield(),
                valuation == null ? null : valuation.pePct5y(),
                valuation == null ? null : valuation.pbPct5y());
    }

    public int historyYears() {
        return Math.max(1, properties.getQuote().getHistoryDays() / 365);
    }

    public void requestSync(String rawSymbol) {
        String symbol = Symbols.normalize(rawSymbol);
        marketRepository.markSyncPending(symbol, historyYears());
        taskRunner.run("invest_history_sync", () -> syncSymbol(symbol));
    }

    public InvestRecords.HistorySync status(String rawSymbol) {
        String symbol = Symbols.normalize(rawSymbol);
        return marketRepository.findSyncStatus(symbol).orElse(null);
    }

    /** 同步单标的：全量回补（默认 10 年）；失败记录错误并抛出。 */
    public InvestRecords.HistorySync syncSymbol(String rawSymbol) {
        String symbol = Symbols.normalize(rawSymbol);
        LocalDate today = LocalDate.now(TradingSession.ZONE);
        LocalDate from = today.minusDays(properties.getQuote().getHistoryDays());
        marketRepository.markSyncPending(symbol, historyYears());
        marketRepository.markSyncRunning(symbol);
        try {
            SyncResult result = fetchRange(symbol, from, today);
            if (result.qfqBars == 0) {
                throw new IllegalStateException("未获取到历史日线，请稍后重试");
            }
            Integer qfqCount = marketRepository.countDaily(symbol);
            Integer rawCount = marketRepository.countDailyRaw(symbol);
            LocalDate earliest = marketRepository.earliestDailyDate(symbol);
            LocalDate latest = marketRepository.latestDailyDate(symbol);
            marketRepository.markSyncSuccess(symbol, qfqCount == null ? 0 : qfqCount,
                    rawCount == null ? 0 : rawCount, earliest, latest);
            indicatorService.computeAndStore(symbol);
            syncValuation(symbol, today);
            log.info("action=invest_history_synced symbol={} qfq={} raw={} range={}~{}",
                    symbol, result.qfqBars, result.rawBars, earliest, latest);
            return status(symbol);
        } catch (Exception exception) {
            String message = exception.getMessage() == null ? exception.getClass().getSimpleName()
                    : exception.getMessage();
            marketRepository.markSyncFailed(symbol, message);
            log.warn("action=invest_history_sync_failed symbol={} error={}", symbol, message);
            throw exception instanceof InvestException investException ? investException
                    : InvestException.upstream("历史数据同步失败: " + message);
        }
    }

    private SyncResult fetchRange(String symbol, LocalDate from, LocalDate to) {
        Exception lastError = null;
        for (QuoteProvider provider : providers) {
            try {
                List<InvestRecords.DailyBar> qfq = provider.historyDaily(symbol, from, to);
                if (qfq.isEmpty()) {
                    continue;
                }
                marketRepository.upsertDaily(qfq);
                List<InvestRecords.DailyBar> raw = provider.historyDailyRaw(symbol, from, to);
                if (!raw.isEmpty()) {
                    marketRepository.upsertDailyRaw(raw);
                }
                return new SyncResult(qfq.size(), raw.size());
            } catch (Exception exception) {
                lastError = exception;
                log.warn("action=invest_history_fetch_failed symbol={} provider={} error={}",
                        symbol, provider.name(), exception.getClass().getSimpleName());
            }
        }
        throw new IllegalStateException(lastError == null ? "无可用数据源" : "所有数据源均失败");
    }

    public void syncValuation(String symbol, LocalDate date) {
        if (valuationProviders.isEmpty()) {
            return;
        }
        try {
            ValuationProvider provider = valuationProviders.get(0);
            ValuationProvider.Valuation valuation = provider.fetch(symbol);
            if (valuation == null || (valuation.peTtm() == null && valuation.pb() == null)) {
                return;
            }
            BigDecimal pePct = valuation.peTtm() == null ? null
                    : percentile(marketRepository.findValuationValues(symbol, "pe"), valuation.peTtm());
            BigDecimal pbPct = valuation.pb() == null ? null
                    : percentile(marketRepository.findValuationValues(symbol, "pb"), valuation.pb());
            marketRepository.upsertValuation(symbol, date, valuation.peTtm(), valuation.pb(),
                    valuation.dividendYield(), pePct, pbPct, valuation.source());
        } catch (Exception exception) {
            log.warn("action=invest_valuation_failed symbol={} error={}",
                    symbol, exception.getClass().getSimpleName());
        }
    }

    private static BigDecimal percentile(List<BigDecimal> values, BigDecimal current) {
        if (values == null || values.size() < 5) {
            return null;
        }
        long lower = values.stream().filter(v -> v.compareTo(current) <= 0).count();
        return BigDecimal.valueOf(lower).multiply(BigDecimal.valueOf(100))
                .divide(BigDecimal.valueOf(values.size()), 2, RoundingMode.HALF_UP);
    }

    /** 交易日收盘后增量刷新所有自选/持仓/规则标的的近期日线，并重算指标与估值。 */
    @Scheduled(cron = "0 40 15 * * MON-FRI", zone = "Asia/Shanghai")
    public void dailyRefresh() {
        LocalDate today = LocalDate.now(ZoneId.of("Asia/Shanghai"));
        LocalDate from = today.minusDays(30);
        for (String symbol : marketRepository.trackedSymbols()) {
            try {
                fetchRange(symbol, from, today);
                marketRepository.markSyncSuccess(symbol, safeCount(marketRepository.countDaily(symbol)),
                        safeCount(marketRepository.countDailyRaw(symbol)),
                        marketRepository.earliestDailyDate(symbol),
                        marketRepository.latestDailyDate(symbol));
                indicatorService.computeAndStore(symbol);
                syncValuation(symbol, today);
            } catch (Exception exception) {
                log.warn("action=invest_daily_data_refresh_failed symbol={} error={}",
                        symbol, exception.getClass().getSimpleName());
            }
        }
    }

    private static int safeCount(Integer value) {
        return value == null ? 0 : value;
    }

    private record SyncResult(int qfqBars, int rawBars) {
    }
}
