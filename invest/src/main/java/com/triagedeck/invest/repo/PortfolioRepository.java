package com.triagedeck.invest.repo;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import com.triagedeck.invest.domain.InvestRecords;

@Repository
public class PortfolioRepository extends InvestRepoSupport {

    private final JdbcTemplate jdbc;

    public PortfolioRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public Optional<InvestRecords.Position> findPosition(String ownerId, String symbol) {
        return jdbc.query("select owner_id, symbol, quantity, avg_cost, realized_pnl, updated_at "
                        + "from invest_position where owner_id = ? and symbol = ?",
                (rs, n) -> mapPosition(rs), ownerId, symbol).stream().findFirst();
    }

    public List<InvestRecords.Position> listPositions(String ownerId) {
        return jdbc.query("select owner_id, symbol, quantity, avg_cost, realized_pnl, updated_at "
                        + "from invest_position where owner_id = ? and quantity > 0 order by symbol",
                (rs, n) -> mapPosition(rs), ownerId);
    }

    public void upsertPosition(String ownerId, String symbol, BigDecimal quantity, BigDecimal avgCost,
                               BigDecimal realizedPnl) {
        jdbc.update("insert into invest_position (owner_id, symbol, quantity, avg_cost, realized_pnl, updated_at) "
                        + "values (?, ?, ?, ?, ?, now()) "
                        + "on conflict (owner_id, symbol) do update set quantity = excluded.quantity, "
                        + "avg_cost = excluded.avg_cost, realized_pnl = excluded.realized_pnl, updated_at = now()",
                ownerId, symbol, quantity, avgCost, realizedPnl);
    }

    public InvestRecords.Trade insertTrade(String ownerId, String symbol, String side, BigDecimal quantity,
                                           BigDecimal price, BigDecimal fee, Instant tradedAt, String note,
                                           UUID reversesTradeId, BigDecimal quantityBefore, BigDecimal quantityAfter) {
        UUID id = UUID.randomUUID();
        jdbc.update("insert into invest_trade (id, owner_id, symbol, side, quantity, price, fee, traded_at, "
                        + "note, reverses_trade_id, quantity_before, quantity_after) "
                        + "values (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)",
                id, ownerId, symbol, side, quantity, price, fee, ts(tradedAt), note, reversesTradeId,
                quantityBefore, quantityAfter);
        return findTrade(ownerId, id).orElseThrow();
    }

    public Optional<InvestRecords.Trade> findTrade(String ownerId, UUID id) {
        return jdbc.query("select id, symbol, side, quantity, price, fee, traded_at, note, reverses_trade_id, "
                        + "quantity_before, quantity_after, created_at from invest_trade where owner_id = ? and id = ?",
                (rs, n) -> mapTrade(rs), ownerId, id).stream().findFirst();
    }

    public List<InvestRecords.Trade> listTrades(String ownerId, String symbol, int limit) {
        if (symbol == null || symbol.isBlank()) {
            return jdbc.query("select id, symbol, side, quantity, price, fee, traded_at, note, reverses_trade_id, "
                            + "quantity_before, quantity_after, created_at from invest_trade where owner_id = ? "
                            + "order by traded_at desc, created_at desc limit ?",
                    (rs, n) -> mapTrade(rs), ownerId, limit);
        }
        return jdbc.query("select id, symbol, side, quantity, price, fee, traded_at, note, reverses_trade_id, "
                        + "quantity_before, quantity_after, created_at from invest_trade where owner_id = ? and symbol = ? "
                        + "order by traded_at desc, created_at desc limit ?",
                (rs, n) -> mapTrade(rs), ownerId, symbol, limit);
    }

    public List<InvestRecords.Trade> listTradesChronological(String ownerId, String symbol) {
        return jdbc.query("select id, symbol, side, quantity, price, fee, traded_at, note, reverses_trade_id, "
                        + "quantity_before, quantity_after, created_at from invest_trade where owner_id = ? and symbol = ? "
                        + "order by traded_at asc, created_at asc, id asc",
                (rs, n) -> mapTrade(rs), ownerId, symbol);
    }

    public boolean hasReverse(String ownerId, UUID tradeId) {
        Integer count = jdbc.queryForObject(
                "select count(*) from invest_trade where owner_id = ? and reverses_trade_id = ?",
                Integer.class, ownerId, tradeId);
        return count != null && count > 0;
    }

    public java.util.Set<UUID> reversedTradeIds(String ownerId) {
        return new java.util.HashSet<>(jdbc.queryForList(
                "select reverses_trade_id from invest_trade where owner_id = ? and reverses_trade_id is not null",
                UUID.class, ownerId));
    }

    public List<String> allPositionSymbols() {
        return jdbc.queryForList("select distinct symbol from invest_position where quantity > 0", String.class);
    }

    private InvestRecords.Position mapPosition(java.sql.ResultSet rs) throws java.sql.SQLException {
        return new InvestRecords.Position(rs.getString("symbol"), dec(rs, "quantity"),
                dec(rs, "avg_cost"), dec(rs, "realized_pnl"), instant(rs, "updated_at"));
    }

    private InvestRecords.Trade mapTrade(java.sql.ResultSet rs) throws java.sql.SQLException {
        return new InvestRecords.Trade(uuid(rs, "id"), rs.getString("symbol"), rs.getString("side"),
                dec(rs, "quantity"), dec(rs, "price"), dec(rs, "fee"), instant(rs, "traded_at"),
                rs.getString("note"), uuid(rs, "reverses_trade_id"),
                rs.getBigDecimal("quantity_before"), rs.getBigDecimal("quantity_after"),
                instant(rs, "created_at"));
    }
}
