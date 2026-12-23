package com.triagedeck.retail.repo;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class RetailDashboardRepository {

    private final JdbcTemplate jdbc;

    public RetailDashboardRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public int[] stockTotals(List<UUID> visibleNodeIds) {
        String where = nodeClause(visibleNodeIds);
        List<Object> args = new ArrayList<>();
        if (visibleNodeIds != null && !visibleNodeIds.isEmpty()) {
            args.addAll(visibleNodeIds);
        }
        Map<String, Object> row = jdbc.queryForMap(
                "select coalesce(sum(on_hand), 0) as on_hand, coalesce(sum(reserved), 0) as reserved "
                        + "from retail_inventory_balance where 1=1" + where, args.toArray());
        return new int[] {((Number) row.get("on_hand")).intValue(), ((Number) row.get("reserved")).intValue()};
    }

    public List<ShortageRow> shortages(List<UUID> visibleNodeIds, int limit) {
        String where = nodeClause(visibleNodeIds);
        List<Object> args = new ArrayList<>();
        if (visibleNodeIds != null && !visibleNodeIds.isEmpty()) {
            args.addAll(visibleNodeIds);
        }
        args.add(limit);
        return jdbc.query("select node_id, sku_code, on_hand, reserved from retail_inventory_balance "
                        + "where on_hand - reserved <= 0 and on_hand > 0" + where
                        + " order by on_hand - reserved, sku_code limit ?",
                (rs, n) -> new ShortageRow(rs.getObject("node_id", UUID.class), rs.getString("sku_code"),
                        rs.getInt("on_hand"), rs.getInt("reserved")), args.toArray());
    }

    public List<CountRow> byChannel(List<UUID> visibleNodeIds) {
        String where = scopeExists(visibleNodeIds);
        List<Object> args = new ArrayList<>();
        if (visibleNodeIds != null && !visibleNodeIds.isEmpty()) {
            args.addAll(visibleNodeIds);
        }
        return jdbc.query("select o.channel as label, count(*) as total from retail_order o where 1=1" + where
                        + " group by o.channel order by o.channel",
                (rs, n) -> new CountRow(rs.getString("label"), rs.getLong("total")), args.toArray());
    }

    public List<NodeStockRow> byNode(List<UUID> visibleNodeIds) {
        String where = nodeClause(visibleNodeIds);
        List<Object> args = new ArrayList<>();
        if (visibleNodeIds != null && !visibleNodeIds.isEmpty()) {
            args.addAll(visibleNodeIds);
        }
        return jdbc.query("select node_id, coalesce(sum(on_hand), 0) as on_hand, coalesce(sum(reserved), 0) as reserved "
                        + "from retail_inventory_balance where 1=1" + where + " group by node_id order by node_id",
                (rs, n) -> new NodeStockRow(rs.getObject("node_id", UUID.class),
                        rs.getInt("on_hand"), rs.getInt("reserved")), args.toArray());
    }

    private static String nodeClause(List<UUID> visibleNodeIds) {
        if (visibleNodeIds == null) {
            return "";
        }
        if (visibleNodeIds.isEmpty()) {
            return " and 1=0";
        }
        return " and node_id in (" + placeholders(visibleNodeIds.size()) + ")";
    }

    private static String scopeExists(List<UUID> visibleNodeIds) {
        if (visibleNodeIds == null) {
            return "";
        }
        if (visibleNodeIds.isEmpty()) {
            return " and 1=0";
        }
        return " and exists (select 1 from retail_order_line l where l.order_id = o.id "
                + "and l.allocated_node_id in (" + placeholders(visibleNodeIds.size()) + "))";
    }

    private static String placeholders(int count) {
        return String.join(",", java.util.Collections.nCopies(count, "?"));
    }

    public record ShortageRow(UUID nodeId, String skuCode, int onHand, int reserved) {
        public int available() {
            return onHand - reserved;
        }
    }

    public record CountRow(String label, long total) {
    }

    public record NodeStockRow(UUID nodeId, int onHand, int reserved) {
        public int available() {
            return onHand - reserved;
        }
    }
}
