package com.triagedeck.invest.repo;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import com.triagedeck.invest.domain.InvestRecords;

@Repository
public class MarketRepository extends InvestRepoSupport {

    private final JdbcTemplate jdbc;

    public MarketRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public void upsertDaily(List<InvestRecords.DailyBar> bars) {
        if (bars == null || bars.isEmpty()) {
            return;
        }
        jdbc.batchUpdate("insert into invest_quote_daily (symbol, trade_date, open, high, low, close, prev_close, "
                        + "volume, amount, change_pct, source, fetched_at) values (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, now()) "
                        + "on conflict (symbol, trade_date) do update set open = excluded.open, high = excluded.high, "
                        + "low = excluded.low, close = excluded.close, prev_close = excluded.prev_close, "
                        + "volume = excluded.volume, amount = excluded.amount, change_pct = excluded.change_pct, "
                        + "source = excluded.source, fetched_at = now()",
                bars, 500, (ps, bar) -> {
                    ps.setString(1, bar.symbol());
                    ps.setObject(2, bar.tradeDate());
                    ps.setBigDecimal(3, bar.open());
                    ps.setBigDecimal(4, bar.high());
                    ps.setBigDecimal(5, bar.low());
                    ps.setBigDecimal(6, bar.close());
                    ps.setBigDecimal(7, bar.prevClose());
                    ps.setBigDecimal(8, bar.volume());
                    ps.setBigDecimal(9, bar.amount());
                    ps.setBigDecimal(10, bar.changePct());
                    ps.setString(11, bar.source());
                });
    }

    public List<InvestRecords.DailyBar> findDaily(String symbol, LocalDate from, LocalDate to) {
        return jdbc.query("select symbol, trade_date, open, high, low, close, prev_close, volume, amount, "
                        + "change_pct, source from invest_quote_daily where symbol = ? "
                        + "and trade_date between ? and ? order by trade_date",
                (rs, n) -> mapDaily(rs), symbol, from, to);
    }

    public List<InvestRecords.DailyBar> findDailyAfter(String symbol, LocalDate after, int limit) {
        return jdbc.query("select symbol, trade_date, open, high, low, close, prev_close, volume, amount, "
                        + "change_pct, source from invest_quote_daily where symbol = ? and trade_date > ? "
                        + "order by trade_date limit ?",
                (rs, n) -> mapDaily(rs), symbol, after, limit);
    }

    public Integer countDaily(String symbol) {
        return jdbc.queryForObject("select count(*) from invest_quote_daily where symbol = ?",
                Integer.class, symbol);
    }

    public LocalDate latestDailyDate(String symbol) {
        return jdbc.queryForObject("select max(trade_date) from invest_quote_daily where symbol = ?",
                LocalDate.class, symbol);
    }

    public void upsertMinute(List<InvestRecords.MinuteBar> bars) {
        if (bars == null || bars.isEmpty()) {
            return;
        }
        jdbc.batchUpdate("insert into invest_quote_minute (symbol, period, trade_time, open, high, low, close, "
                        + "volume, amount, fetched_at) values (?, ?, ?, ?, ?, ?, ?, ?, ?, now()) "
                        + "on conflict (symbol, period, trade_time) do update set open = excluded.open, "
                        + "high = excluded.high, low = excluded.low, close = excluded.close, "
                        + "volume = excluded.volume, amount = excluded.amount, fetched_at = now()",
                bars, 500, (ps, bar) -> {
                    ps.setString(1, bar.symbol());
                    ps.setString(2, bar.period());
                    ps.setTimestamp(3, ts(bar.tradeTime()));
                    ps.setBigDecimal(4, bar.open());
                    ps.setBigDecimal(5, bar.high());
                    ps.setBigDecimal(6, bar.low());
                    ps.setBigDecimal(7, bar.close());
                    ps.setBigDecimal(8, bar.volume());
                    ps.setBigDecimal(9, bar.amount());
                });
    }

    public List<InvestRecords.MinuteBar> findMinute(String symbol, String period, Instant from, Instant to) {
        return jdbc.query("select symbol, period, trade_time, open, high, low, close, volume, amount "
                        + "from invest_quote_minute where symbol = ? and period = ? "
                        + "and trade_time between ? and ? order by trade_time",
                (rs, n) -> new InvestRecords.MinuteBar(rs.getString("symbol"), rs.getString("period"),
                        instant(rs, "trade_time"), dec(rs, "open"), dec(rs, "high"), dec(rs, "low"),
                        dec(rs, "close"), dec(rs, "volume"), dec(rs, "amount")),
                symbol, period, ts(from), ts(to));
    }

    public int deleteMinuteBefore(Instant threshold) {
        return jdbc.update("delete from invest_quote_minute where trade_time < ?", ts(threshold));
    }

    public List<String> trackedSymbols() {
        return jdbc.queryForList("select distinct symbol from ("
                + "select symbol from invest_watchlist union select symbol from invest_position where quantity > 0 "
                + "union select symbol from invest_alert_rule where enabled = true) t", String.class);
    }

    public void upsertDailyRaw(List<InvestRecords.DailyBar> bars) {
        if (bars == null || bars.isEmpty()) {
            return;
        }
        jdbc.batchUpdate("insert into invest_quote_daily_raw (symbol, trade_date, open, high, low, close, "
                        + "prev_close, volume, amount, change_pct, source, fetched_at) "
                        + "values (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, now()) "
                        + "on conflict (symbol, trade_date) do update set open = excluded.open, high = excluded.high, "
                        + "low = excluded.low, close = excluded.close, prev_close = excluded.prev_close, "
                        + "volume = excluded.volume, amount = excluded.amount, change_pct = excluded.change_pct, "
                        + "source = excluded.source, fetched_at = now()",
                bars, 500, (ps, bar) -> {
                    ps.setString(1, bar.symbol());
                    ps.setObject(2, bar.tradeDate());
                    ps.setBigDecimal(3, bar.open());
                    ps.setBigDecimal(4, bar.high());
                    ps.setBigDecimal(5, bar.low());
                    ps.setBigDecimal(6, bar.close());
                    ps.setBigDecimal(7, bar.prevClose());
                    ps.setBigDecimal(8, bar.volume());
                    ps.setBigDecimal(9, bar.amount());
                    ps.setBigDecimal(10, bar.changePct());
                    ps.setString(11, bar.source());
                });
    }

    public List<InvestRecords.DailyBar> findDailyRaw(String symbol, LocalDate from, LocalDate to) {
        return jdbc.query("select symbol, trade_date, open, high, low, close, prev_close, volume, amount, "
                        + "change_pct, source from invest_quote_daily_raw where symbol = ? "
                        + "and trade_date between ? and ? order by trade_date",
                (rs, n) -> mapDaily(rs), symbol, from, to);
    }

    public Integer countDailyRaw(String symbol) {
        return jdbc.queryForObject("select count(*) from invest_quote_daily_raw where symbol = ?",
                Integer.class, symbol);
    }

    public LocalDate earliestDailyDate(String symbol) {
        return jdbc.queryForObject("select min(trade_date) from invest_quote_daily where symbol = ?",
                LocalDate.class, symbol);
    }

    public void upsertIndicator(String symbol, LocalDate tradeDate, String benchmarkSymbol, String metricsJson) {
        jdbc.update("insert into invest_quote_indicator (symbol, trade_date, benchmark_symbol, metrics, computed_at) "
                        + "values (?, ?, ?, cast(? as jsonb), now()) "
                        + "on conflict (symbol, trade_date) do update set benchmark_symbol = excluded.benchmark_symbol, "
                        + "metrics = excluded.metrics, computed_at = now()",
                symbol, tradeDate, benchmarkSymbol, metricsJson);
    }

    public java.util.Optional<InvestRecords.IndicatorSnapshot> findLatestIndicator(String symbol) {
        return jdbc.query("select symbol, trade_date, benchmark_symbol, metrics, computed_at "
                        + "from invest_quote_indicator where symbol = ? order by trade_date desc limit 1",
                (rs, n) -> new InvestRecords.IndicatorSnapshot(rs.getString("symbol"),
                        localDate(rs, "trade_date"), rs.getString("benchmark_symbol"),
                        rs.getString("metrics"), instant(rs, "computed_at")), symbol).stream().findFirst();
    }

    public java.util.Optional<InvestRecords.IndicatorSnapshot> findIndicator(String symbol, LocalDate date) {
        return jdbc.query("select symbol, trade_date, benchmark_symbol, metrics, computed_at "
                        + "from invest_quote_indicator where symbol = ? and trade_date = ?",
                (rs, n) -> new InvestRecords.IndicatorSnapshot(rs.getString("symbol"),
                        localDate(rs, "trade_date"), rs.getString("benchmark_symbol"),
                        rs.getString("metrics"), instant(rs, "computed_at")), symbol, date).stream().findFirst();
    }

    public void upsertValuation(String symbol, LocalDate tradeDate, java.math.BigDecimal peTtm,
                                java.math.BigDecimal pb, java.math.BigDecimal dividendYield,
                                java.math.BigDecimal pePct5y, java.math.BigDecimal pbPct5y, String source) {
        jdbc.update("insert into invest_valuation_daily (symbol, trade_date, pe_ttm, pb, dividend_yield, "
                        + "pe_pct_5y, pb_pct_5y, source, fetched_at) values (?, ?, ?, ?, ?, ?, ?, ?, now()) "
                        + "on conflict (symbol, trade_date) do update set pe_ttm = excluded.pe_ttm, "
                        + "pb = excluded.pb, dividend_yield = excluded.dividend_yield, "
                        + "pe_pct_5y = excluded.pe_pct_5y, pb_pct_5y = excluded.pb_pct_5y, "
                        + "source = excluded.source, fetched_at = now()",
                symbol, tradeDate, peTtm, pb, dividendYield, pePct5y, pbPct5y, source);
    }

    public java.util.Optional<InvestRecords.Valuation> findLatestValuation(String symbol) {
        return jdbc.query("select symbol, trade_date, pe_ttm, pb, dividend_yield, pe_pct_5y, pb_pct_5y, "
                        + "source, fetched_at from invest_valuation_daily where symbol = ? "
                        + "order by trade_date desc limit 1",
                (rs, n) -> new InvestRecords.Valuation(rs.getString("symbol"), localDate(rs, "trade_date"),
                        rs.getBigDecimal("pe_ttm"), rs.getBigDecimal("pb"),
                        rs.getBigDecimal("dividend_yield"), rs.getBigDecimal("pe_pct_5y"),
                        rs.getBigDecimal("pb_pct_5y"), rs.getString("source"),
                        instant(rs, "fetched_at")), symbol).stream().findFirst();
    }

    public List<java.math.BigDecimal> findValuationValues(String symbol, String column) {
        String col = "pb".equals(column) ? "pb" : "pe_ttm";
        return jdbc.queryForList("select " + col + " from invest_valuation_daily "
                + "where symbol = ? and " + col + " is not null order by trade_date", java.math.BigDecimal.class, symbol);
    }

    public void markSyncPending(String symbol, int years) {
        jdbc.update("insert into invest_history_sync (symbol, status, years, requested_at) "
                        + "values (?, 'PENDING', ?, now()) on conflict (symbol) do update set "
                        + "status = 'PENDING', years = excluded.years, requested_at = now(), "
                        + "last_error = null, finished_at = null", symbol, years);
    }

    public void markSyncRunning(String symbol) {
        jdbc.update("update invest_history_sync set status = 'RUNNING', started_at = now(), last_error = null "
                + "where symbol = ?", symbol);
    }

    public void markSyncSuccess(String symbol, int qfqBars, int rawBars, LocalDate earliest, LocalDate latest) {
        jdbc.update("update invest_history_sync set status = 'SUCCESS', qfq_bars = ?, raw_bars = ?, "
                        + "earliest_date = ?, latest_date = ?, last_error = null, finished_at = now() "
                        + "where symbol = ?", qfqBars, rawBars, earliest, latest, symbol);
    }

    public void markSyncFailed(String symbol, String error) {
        String message = error == null ? "unknown" : error;
        if (message.length() > 500) {
            message = message.substring(0, 500);
        }
        jdbc.update("update invest_history_sync set status = 'FAILED', last_error = ?, finished_at = now() "
                + "where symbol = ?", message, symbol);
    }

    public java.util.Optional<InvestRecords.HistorySync> findSyncStatus(String symbol) {
        return jdbc.query("select symbol, status, years, qfq_bars, raw_bars, earliest_date, latest_date, "
                        + "last_error, requested_at, started_at, finished_at from invest_history_sync "
                        + "where symbol = ?",
                (rs, n) -> new InvestRecords.HistorySync(rs.getString("symbol"), rs.getString("status"),
                        rs.getInt("years"), rs.getInt("qfq_bars"), rs.getInt("raw_bars"),
                        localDate(rs, "earliest_date"), localDate(rs, "latest_date"),
                        rs.getString("last_error"), instant(rs, "requested_at"),
                        instant(rs, "started_at"), instant(rs, "finished_at")), symbol).stream().findFirst();
    }

    private InvestRecords.DailyBar mapDaily(java.sql.ResultSet rs) throws java.sql.SQLException {
        return new InvestRecords.DailyBar(rs.getString("symbol"), localDate(rs, "trade_date"),
                dec(rs, "open"), dec(rs, "high"), dec(rs, "low"), dec(rs, "close"), dec(rs, "prev_close"),
                dec(rs, "volume"), dec(rs, "amount"), dec(rs, "change_pct"), rs.getString("source"));
    }
}
