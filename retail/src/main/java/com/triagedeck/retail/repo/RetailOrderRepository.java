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
public class RetailOrderRepository {

    private final JdbcTemplate jdbc;

    public RetailOrderRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public boolean insertOrderIfAbsent(UUID id, String channel, UUID shopId, String externalNo,
                                       String buyerName, String receiverRegion) {
        return jdbc.update("insert into retail_order "
                + "(id, channel, shop_id, external_order_no, status, buyer_name, receiver_region) "
                + "values (?, ?, ?, ?, 'PENDING_REVIEW', ?, ?) "
                + "on conflict (channel, shop_id, external_order_no) do nothing",
                id, channel, shopId, externalNo, buyerName, receiverRegion) == 1;
    }

    public Optional<RetailRecords.Order> findByExternal(String channel, UUID shopId, String externalNo) {
        return jdbc.query("select id, channel, shop_id, external_order_no, status, buyer_name, receiver_region, "
                        + "cancel_reason, created_at, updated_at from retail_order "
                        + "where channel = ? and shop_id = ? and external_order_no = ?",
                (rs, n) -> mapOrder(rs), channel, shopId, externalNo).stream().findFirst();
    }

    public Optional<RetailRecords.Order> findOrder(UUID id) {
        return jdbc.query("select id, channel, shop_id, external_order_no, status, buyer_name, receiver_region, "
                        + "cancel_reason, created_at, updated_at from retail_order where id = ?",
                (rs, n) -> mapOrder(rs), id).stream().findFirst();
    }

    public List<RetailRecords.Order> listOrders(List<UUID> visibleNodeIds, String status, String channel,
                                                UUID shopId, int limit, int offset) {
        StringBuilder sql = new StringBuilder(
                "select o.id, o.channel, o.shop_id, o.external_order_no, o.status, o.buyer_name, "
                        + "o.receiver_region, o.cancel_reason, o.created_at, o.updated_at from retail_order o where 1=1");
        List<Object> args = new ArrayList<>();
        appendOrderFilters(sql, args, visibleNodeIds, status, channel, shopId);
        sql.append(" order by o.created_at desc, o.id limit ? offset ?");
        args.add(limit);
        args.add(offset);
        return jdbc.query(sql.toString(), (rs, n) -> mapOrder(rs), args.toArray());
    }

    public long countOrders(List<UUID> visibleNodeIds, String status, String channel, UUID shopId) {
        StringBuilder sql = new StringBuilder("select count(*) from retail_order o where 1=1");
        List<Object> args = new ArrayList<>();
        appendOrderFilters(sql, args, visibleNodeIds, status, channel, shopId);
        Long count = jdbc.queryForObject(sql.toString(), Long.class, args.toArray());
        return count == null ? 0 : count;
    }

    public List<RetailRecords.OrderLine> findLines(UUID orderId) {
        return jdbc.query("select id, order_id, line_no, external_sku, erp_sku_code, qty, allocated_node_id, "
                        + "created_at from retail_order_line where order_id = ? order by line_no",
                (rs, n) -> new RetailRecords.OrderLine(
                        uuid(rs, "id"), uuid(rs, "order_id"), rs.getInt("line_no"),
                        rs.getString("external_sku"), rs.getString("erp_sku_code"), rs.getInt("qty"),
                        uuid(rs, "allocated_node_id"), instant(rs, "created_at")), orderId);
    }

    public boolean insertLine(UUID id, UUID orderId, int lineNo, String externalSku, int qty) {
        return jdbc.update("insert into retail_order_line "
                + "(id, order_id, line_no, external_sku, qty) values (?, ?, ?, ?, ?) "
                + "on conflict (order_id, line_no) do nothing",
                id, orderId, lineNo, externalSku, qty) == 1;
    }

    public Optional<String> activeMapping(String channel, UUID shopId, String externalSku) {
        return jdbc.queryForList("select erp_sku_code from retail_sku_mapping "
                        + "where channel = ? and shop_id = ? and external_sku = ? and status = 'ACTIVE'",
                String.class, channel, shopId, externalSku).stream().findFirst();
    }

    public void assignLine(UUID lineId, String erpSkuCode, UUID nodeId) {
        jdbc.update("update retail_order_line set erp_sku_code = ?, allocated_node_id = ? where id = ?",
                erpSkuCode, nodeId, lineId);
    }

    public int transition(UUID orderId, String fromStatus, String toStatus, String cancelReason) {
        return jdbc.update("update retail_order set status = ?, cancel_reason = coalesce(?, cancel_reason), "
                        + "updated_at = now() where id = ? and status = ?",
                toStatus, cancelReason, orderId, fromStatus);
    }

    public Long countByStatus(List<UUID> visibleNodeIds, String status) {
        StringBuilder sql = new StringBuilder("select count(*) from retail_order o where o.status = ?");
        List<Object> args = new ArrayList<>();
        args.add(status);
        appendOrderFilters(sql, args, visibleNodeIds, null, null, null);
        return jdbc.queryForObject(sql.toString(), Long.class, args.toArray());
    }

    public List<RetailRecords.Order> overdue(List<UUID> visibleNodeIds, String status, int limit) {
        StringBuilder sql = new StringBuilder(
                "select o.id, o.channel, o.shop_id, o.external_order_no, o.status, o.buyer_name, "
                        + "o.receiver_region, o.cancel_reason, o.created_at, o.updated_at from retail_order o where 1=1");
        List<Object> args = new ArrayList<>();
        appendOrderFilters(sql, args, visibleNodeIds, status, null, null);
        sql.append(" and o.updated_at < now() - interval '24 hours' order by o.created_at limit ?");
        args.add(limit);
        return jdbc.query(sql.toString(), (rs, n) -> mapOrder(rs), args.toArray());
    }

    private static void appendOrderFilters(StringBuilder sql, List<Object> args, List<UUID> visibleNodeIds,
                                           String status, String channel, UUID shopId) {
        if (visibleNodeIds != null) {
            if (visibleNodeIds.isEmpty()) {
                sql.append(" and 1=0");
            } else {
                sql.append(" and exists (select 1 from retail_order_line l where l.order_id = o.id and l.allocated_node_id in (");
                for (int i = 0; i < visibleNodeIds.size(); i++) {
                    sql.append(i == 0 ? "?" : ",?");
                    args.add(visibleNodeIds.get(i));
                }
                sql.append("))");
            }
        }
        if (status != null && !status.isBlank()) {
            sql.append(" and o.status = ?");
            args.add(status);
        }
        if (channel != null && !channel.isBlank()) {
            sql.append(" and o.channel = ?");
            args.add(channel);
        }
        if (shopId != null) {
            sql.append(" and o.shop_id = ?");
            args.add(shopId);
        }
    }

    private static RetailRecords.Order mapOrder(ResultSet rs) throws SQLException {
        return new RetailRecords.Order(
                uuid(rs, "id"), rs.getString("channel"), uuid(rs, "shop_id"),
                rs.getString("external_order_no"), rs.getString("status"), rs.getString("buyer_name"),
                rs.getString("receiver_region"), rs.getString("cancel_reason"),
                instant(rs, "created_at"), instant(rs, "updated_at"));
    }

    private static UUID uuid(ResultSet rs, String column) throws SQLException {
        return rs.getObject(column, UUID.class);
    }

    private static Instant instant(ResultSet rs, String column) throws SQLException {
        Timestamp value = rs.getTimestamp(column);
        return value == null ? null : value.toInstant();
    }
}
