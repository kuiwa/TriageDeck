package com.triagedeck.invest.repo;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import com.triagedeck.invest.domain.InvestRecords;

@Repository
public class WatchlistRepository extends InvestRepoSupport {

    private final JdbcTemplate jdbc;

    public WatchlistRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public List<InvestRecords.WatchItem> list(String ownerId) {
        return jdbc.query("select id, symbol, name, type, sort_order, created_at from invest_watchlist "
                        + "where owner_id = ? order by sort_order, created_at",
                (rs, n) -> map(rs), ownerId);
    }

    public Optional<InvestRecords.WatchItem> find(String ownerId, UUID id) {
        return jdbc.query("select id, symbol, name, type, sort_order, created_at from invest_watchlist "
                        + "where owner_id = ? and id = ?", (rs, n) -> map(rs), ownerId, id).stream().findFirst();
    }

    public InvestRecords.WatchItem add(String ownerId, String symbol, String name, String type) {
        UUID id = UUID.randomUUID();
        Integer max = jdbc.queryForObject(
                "select coalesce(max(sort_order), 0) + 1 from invest_watchlist where owner_id = ?",
                Integer.class, ownerId);
        int sort = max == null ? 1 : max;
        jdbc.update("insert into invest_watchlist (id, owner_id, symbol, name, type, sort_order) "
                        + "values (?, ?, ?, ?, ?, ?) "
                        + "on conflict (owner_id, symbol) do update set name = excluded.name, type = excluded.type",
                id, ownerId, symbol, name, type, sort);
        return jdbc.query("select id, symbol, name, type, sort_order, created_at from invest_watchlist "
                        + "where owner_id = ? and symbol = ?", (rs, n) -> map(rs), ownerId, symbol)
                .stream().findFirst().orElseThrow();
    }

    public int reorder(String ownerId, UUID id, int sortOrder) {
        return jdbc.update("update invest_watchlist set sort_order = ? where owner_id = ? and id = ?",
                sortOrder, ownerId, id);
    }

    public int delete(String ownerId, UUID id) {
        return jdbc.update("delete from invest_watchlist where owner_id = ? and id = ?", ownerId, id);
    }

    public List<String> allSymbols() {
        return jdbc.queryForList("select distinct symbol from invest_watchlist", String.class);
    }

    private InvestRecords.WatchItem map(java.sql.ResultSet rs) throws java.sql.SQLException {
        return new InvestRecords.WatchItem(uuid(rs, "id"), rs.getString("symbol"), rs.getString("name"),
                rs.getString("type"), rs.getInt("sort_order"), instant(rs, "created_at"));
    }
}
