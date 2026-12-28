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

    private InvestRecords.DailyBar mapDaily(java.sql.ResultSet rs) throws java.sql.SQLException {
        return new InvestRecords.DailyBar(rs.getString("symbol"), localDate(rs, "trade_date"),
                dec(rs, "open"), dec(rs, "high"), dec(rs, "low"), dec(rs, "close"), dec(rs, "prev_close"),
                dec(rs, "volume"), dec(rs, "amount"), dec(rs, "change_pct"), rs.getString("source"));
    }
}
