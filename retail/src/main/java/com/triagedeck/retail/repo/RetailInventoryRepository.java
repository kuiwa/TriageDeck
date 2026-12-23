package com.triagedeck.retail.repo;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import com.triagedeck.retail.domain.RetailRecords;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class RetailInventoryRepository {

    private final JdbcTemplate jdbc;

    public RetailInventoryRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public List<UUID> nodeIdsForDealer(UUID dealerId) {
        return jdbc.queryForList("select id from retail_inventory_node where dealer_id = ?", UUID.class, dealerId);
    }

    public List<UUID> factoryNodeIds() {
        return jdbc.queryForList(
                "select id from retail_inventory_node where node_type = 'FACTORY_WAREHOUSE' and status = 'ACTIVE' "
                        + "order by code", UUID.class);
    }

    public List<RetailRecords.Balance> findBalances(
            List<UUID> visibleNodeIds, UUID nodeIdFilter, String skuCode, int limit, int offset) {
        StringBuilder sql = new StringBuilder(
                "select id, node_id, sku_code, on_hand, reserved, updated_at from retail_inventory_balance where 1=1");
        List<Object> args = new ArrayList<>();
        appendScope(sql, args, visibleNodeIds, nodeIdFilter);
        if (skuCode != null && !skuCode.isBlank()) {
            sql.append(" and sku_code = ?");
            args.add(skuCode);
        }
        sql.append(" order by node_id, sku_code limit ? offset ?");
        args.add(limit);
        args.add(offset);
        return jdbc.query(sql.toString(), (rs, n) -> new RetailRecords.Balance(
                uuid(rs, "id"), uuid(rs, "node_id"), rs.getString("sku_code"),
                rs.getInt("on_hand"), rs.getInt("reserved"), instant(rs, "updated_at")),
                args.toArray());
    }

    public long countBalances(List<UUID> visibleNodeIds, UUID nodeIdFilter, String skuCode) {
        StringBuilder sql = new StringBuilder("select count(*) from retail_inventory_balance where 1=1");
        List<Object> args = new ArrayList<>();
        appendScope(sql, args, visibleNodeIds, nodeIdFilter);
        if (skuCode != null && !skuCode.isBlank()) {
            sql.append(" and sku_code = ?");
            args.add(skuCode);
        }
        Long count = jdbc.queryForObject(sql.toString(), Long.class, args.toArray());
        return count == null ? 0 : count;
    }

    public List<RetailRecords.Ledger> findLedger(
            List<UUID> visibleNodeIds, UUID nodeIdFilter, String skuCode, String bizType, int limit, int offset) {
        StringBuilder sql = new StringBuilder(
                "select id, node_id, sku_code, biz_type, biz_no, qty_delta, on_hand_after, reserved_after, "
                        + "operator_id, occurred_at, trace_id from retail_inventory_ledger where 1=1");
        List<Object> args = new ArrayList<>();
        appendScope(sql, args, visibleNodeIds, nodeIdFilter);
        if (skuCode != null && !skuCode.isBlank()) {
            sql.append(" and sku_code = ?");
            args.add(skuCode);
        }
        if (bizType != null && !bizType.isBlank()) {
            sql.append(" and biz_type = ?");
            args.add(bizType);
        }
        sql.append(" order by occurred_at desc, id limit ? offset ?");
        args.add(limit);
        args.add(offset);
        return jdbc.query(sql.toString(), (rs, n) -> new RetailRecords.Ledger(
                uuid(rs, "id"), uuid(rs, "node_id"), rs.getString("sku_code"), rs.getString("biz_type"),
                rs.getString("biz_no"), rs.getInt("qty_delta"), rs.getInt("on_hand_after"),
                rs.getInt("reserved_after"), rs.getString("operator_id"),
                instant(rs, "occurred_at"), rs.getString("trace_id")),
                args.toArray());
    }

    public long countLedger(
            List<UUID> visibleNodeIds, UUID nodeIdFilter, String skuCode, String bizType) {
        StringBuilder sql = new StringBuilder("select count(*) from retail_inventory_ledger where 1=1");
        List<Object> args = new ArrayList<>();
        appendScope(sql, args, visibleNodeIds, nodeIdFilter);
        if (skuCode != null && !skuCode.isBlank()) {
            sql.append(" and sku_code = ?");
            args.add(skuCode);
        }
        if (bizType != null && !bizType.isBlank()) {
            sql.append(" and biz_type = ?");
            args.add(bizType);
        }
        Long count = jdbc.queryForObject(sql.toString(), Long.class, args.toArray());
        return count == null ? 0 : count;
    }

    public Optional<RetailRecords.Balance> findBalance(UUID nodeId, String skuCode) {
        List<RetailRecords.Balance> rows = jdbc.query(
                "select id, node_id, sku_code, on_hand, reserved, updated_at "
                        + "from retail_inventory_balance where node_id = ? and sku_code = ?",
                (rs, n) -> new RetailRecords.Balance(
                        uuid(rs, "id"), uuid(rs, "node_id"), rs.getString("sku_code"),
                        rs.getInt("on_hand"), rs.getInt("reserved"), instant(rs, "updated_at")),
                nodeId, skuCode);
        return rows.stream().findFirst();
    }

    public int addOnHand(UUID nodeId, String skuCode, int delta) {
        jdbc.update("insert into retail_inventory_balance (id, node_id, sku_code, on_hand, reserved) "
                + "values (?, ?, ?, 0, 0) on conflict (node_id, sku_code) do nothing",
                UUID.randomUUID(), nodeId, skuCode);
        return jdbc.update("update retail_inventory_balance set on_hand = on_hand + ?, updated_at = now() "
                + "where node_id = ? and sku_code = ? and on_hand + ? >= 0 and on_hand + ? >= reserved",
                delta, nodeId, skuCode, delta, delta);
    }

    public int reserve(UUID nodeId, String skuCode, int qty) {
        return jdbc.update("update retail_inventory_balance set reserved = reserved + ?, updated_at = now() "
                + "where node_id = ? and sku_code = ? and on_hand - reserved >= ?",
                qty, nodeId, skuCode, qty);
    }

    public int release(UUID nodeId, String skuCode, int qty) {
        return jdbc.update("update retail_inventory_balance set reserved = reserved - ?, updated_at = now() "
                + "where node_id = ? and sku_code = ? and reserved >= ?",
                qty, nodeId, skuCode, qty);
    }

    public int consume(UUID nodeId, String skuCode, int qty) {
        return jdbc.update("update retail_inventory_balance "
                + "set on_hand = on_hand - ?, reserved = reserved - ?, updated_at = now() "
                + "where node_id = ? and sku_code = ? and on_hand >= ? and reserved >= ?",
                qty, qty, nodeId, skuCode, qty, qty);
    }

    public void insertLedger(UUID nodeId, String skuCode, String bizType, String bizNo, int qtyDelta,
                             int onHandAfter, int reservedAfter, String operatorId, String traceId) {
        jdbc.update("insert into retail_inventory_ledger "
                + "(id, node_id, sku_code, biz_type, biz_no, qty_delta, on_hand_after, reserved_after, "
                + "operator_id, occurred_at, trace_id) values (?, ?, ?, ?, ?, ?, ?, ?, ?, now(), ?)",
                UUID.randomUUID(), nodeId, skuCode, bizType, bizNo, qtyDelta, onHandAfter, reservedAfter,
                operatorId, traceId);
    }

    public void insertReservation(UUID orderId, UUID orderLineId, UUID nodeId, String skuCode, int qty) {
        jdbc.update("insert into retail_stock_reservation "
                + "(id, order_id, order_line_id, node_id, sku_code, qty, status) "
                + "values (?, ?, ?, ?, ?, ?, 'RESERVED') "
                + "on conflict (order_id, order_line_id, node_id, sku_code) do update "
                + "set qty = excluded.qty, status = 'RESERVED', updated_at = now() "
                + "where retail_stock_reservation.status = 'RELEASED'",
                UUID.randomUUID(), orderId, orderLineId, nodeId, skuCode, qty);
    }

    public List<RetailRecords.Reservation> findReservationsByOrder(UUID orderId, String status) {
        return jdbc.query("select id, order_id, order_line_id, node_id, sku_code, qty, status "
                        + "from retail_stock_reservation where order_id = ? and status = ? order by created_at, id",
                (rs, n) -> new RetailRecords.Reservation(
                        uuid(rs, "id"), uuid(rs, "order_id"), uuid(rs, "order_line_id"),
                        uuid(rs, "node_id"), rs.getString("sku_code"), rs.getInt("qty"), rs.getString("status")),
                orderId, status);
    }

    public int updateReservationStatus(UUID reservationId, String fromStatus, String toStatus) {
        return jdbc.update("update retail_stock_reservation set status = ?, updated_at = now() "
                + "where id = ? and status = ?", toStatus, reservationId, fromStatus);
    }

    private static void appendScope(StringBuilder sql, List<Object> args,
                                    List<UUID> visibleNodeIds, UUID nodeIdFilter) {
        if (visibleNodeIds != null) {
            if (visibleNodeIds.isEmpty()) {
                sql.append(" and 1=0");
            } else {
                sql.append(" and node_id in (");
                for (int i = 0; i < visibleNodeIds.size(); i++) {
                    sql.append(i == 0 ? "?" : ",?");
                    args.add(visibleNodeIds.get(i));
                }
                sql.append(")");
            }
        }
        if (nodeIdFilter != null) {
            sql.append(" and node_id = ?");
            args.add(nodeIdFilter);
        }
    }

    private static UUID uuid(ResultSet rs, String column) throws SQLException {
        return rs.getObject(column, UUID.class);
    }

    private static Instant instant(ResultSet rs, String column) throws SQLException {
        Timestamp value = rs.getTimestamp(column);
        return value == null ? null : value.toInstant();
    }
}
