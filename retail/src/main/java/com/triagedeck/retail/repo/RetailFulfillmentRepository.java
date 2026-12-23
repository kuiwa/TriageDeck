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
public class RetailFulfillmentRepository {

    private final JdbcTemplate jdbc;

    public RetailFulfillmentRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public void insertOutbound(UUID id, String outboundNo, UUID orderId, UUID nodeId) {
        jdbc.update("insert into retail_outbound (id, outbound_no, order_id, node_id, status) "
                + "values (?, ?, ?, ?, 'CREATED') on conflict (outbound_no) do nothing",
                id, outboundNo, orderId, nodeId);
    }

    public void insertOutboundLine(UUID outboundId, UUID orderLineId, String skuCode, int qty) {
        jdbc.update("insert into retail_outbound_line (id, outbound_id, order_line_id, sku_code, qty) "
                + "values (?, ?, ?, ?, ?) on conflict (outbound_id, order_line_id) do nothing",
                UUID.randomUUID(), outboundId, orderLineId, skuCode, qty);
    }

    public void insertDelivery(UUID outboundId) {
        jdbc.update("insert into retail_delivery_install (id, outbound_id, status) "
                + "values (?, ?, 'PENDING_APPOINTMENT') on conflict (outbound_id) do nothing",
                UUID.randomUUID(), outboundId);
    }

    public List<RetailRecords.Outbound> findOutbounds(
            List<UUID> visibleNodeIds, String status, UUID orderId, int limit, int offset) {
        StringBuilder sql = new StringBuilder(
                "select id, outbound_no, order_id, node_id, status, carrier, tracking_no, shipped_at, "
                        + "created_at, updated_at from retail_outbound where 1=1");
        List<Object> args = new ArrayList<>();
        appendFilters(sql, args, visibleNodeIds, status, orderId);
        sql.append(" order by created_at desc, id limit ? offset ?");
        args.add(limit);
        args.add(offset);
        return jdbc.query(sql.toString(), (rs, n) -> mapOutbound(rs), args.toArray());
    }

    public long countOutbounds(List<UUID> visibleNodeIds, String status, UUID orderId) {
        StringBuilder sql = new StringBuilder("select count(*) from retail_outbound where 1=1");
        List<Object> args = new ArrayList<>();
        appendFilters(sql, args, visibleNodeIds, status, orderId);
        Long count = jdbc.queryForObject(sql.toString(), Long.class, args.toArray());
        return count == null ? 0 : count;
    }

    public Optional<RetailRecords.Outbound> findOutbound(UUID id) {
        return jdbc.query("select id, outbound_no, order_id, node_id, status, carrier, tracking_no, shipped_at, "
                        + "created_at, updated_at from retail_outbound where id = ?",
                (rs, n) -> mapOutbound(rs), id).stream().findFirst();
    }

    public List<RetailRecords.OutboundLine> findOutboundLines(UUID outboundId) {
        return jdbc.query("select id, outbound_id, order_line_id, sku_code, qty from retail_outbound_line "
                        + "where outbound_id = ? order by id",
                (rs, n) -> new RetailRecords.OutboundLine(
                        uuid(rs, "id"), uuid(rs, "outbound_id"), uuid(rs, "order_line_id"),
                        rs.getString("sku_code"), rs.getInt("qty")), outboundId);
    }

    public int transitionOutbound(UUID id, String fromStatus, String toStatus, String carrier, String trackingNo) {
        return jdbc.update("update retail_outbound set status = ?, "
                        + "carrier = coalesce(?, carrier), tracking_no = coalesce(?, tracking_no), "
                        + "shipped_at = case when ? = 'SHIPPED' then now() else shipped_at end, "
                        + "updated_at = now() where id = ? and status = ?",
                toStatus, carrier, trackingNo, toStatus, id, fromStatus);
    }

    public Optional<RetailRecords.Delivery> findDelivery(UUID id) {
        return jdbc.query("select id, outbound_id, status, appointment_at, delivered_at, installed_at, "
                        + "signed_at, exception_type, remark, created_at, updated_at "
                        + "from retail_delivery_install where id = ?",
                (rs, n) -> mapDelivery(rs), id).stream().findFirst();
    }

    public Optional<RetailRecords.Delivery> findDeliveryByOutbound(UUID outboundId) {
        return jdbc.query("select id, outbound_id, status, appointment_at, delivered_at, installed_at, "
                        + "signed_at, exception_type, remark, created_at, updated_at "
                        + "from retail_delivery_install where outbound_id = ?",
                (rs, n) -> mapDelivery(rs), outboundId).stream().findFirst();
    }

    public List<RetailRecords.Delivery> findDeliveries(
            List<UUID> visibleNodeIds, String status, int limit, int offset) {
        StringBuilder sql = new StringBuilder(
                "select d.id, d.outbound_id, d.status, d.appointment_at, d.delivered_at, d.installed_at, "
                        + "d.signed_at, d.exception_type, d.remark, d.created_at, d.updated_at "
                        + "from retail_delivery_install d join retail_outbound o on o.id = d.outbound_id where 1=1");
        List<Object> args = new ArrayList<>();
        if (visibleNodeIds != null) {
            if (visibleNodeIds.isEmpty()) {
                sql.append(" and 1=0");
            } else {
                sql.append(" and o.node_id in (");
                for (int i = 0; i < visibleNodeIds.size(); i++) {
                    sql.append(i == 0 ? "?" : ",?");
                    args.add(visibleNodeIds.get(i));
                }
                sql.append(")");
            }
        }
        if (status != null && !status.isBlank()) {
            sql.append(" and d.status = ?");
            args.add(status);
        }
        sql.append(" order by d.created_at desc, d.id limit ? offset ?");
        args.add(limit);
        args.add(offset);
        return jdbc.query(sql.toString(), (rs, n) -> mapDelivery(rs), args.toArray());
    }

    public long countDeliveries(List<UUID> visibleNodeIds, String status) {
        StringBuilder sql = new StringBuilder(
                "select count(*) from retail_delivery_install d join retail_outbound o on o.id = d.outbound_id where 1=1");
        List<Object> args = new ArrayList<>();
        if (visibleNodeIds != null) {
            if (visibleNodeIds.isEmpty()) {
                sql.append(" and 1=0");
            } else {
                sql.append(" and o.node_id in (");
                for (int i = 0; i < visibleNodeIds.size(); i++) {
                    sql.append(i == 0 ? "?" : ",?");
                    args.add(visibleNodeIds.get(i));
                }
                sql.append(")");
            }
        }
        if (status != null && !status.isBlank()) {
            sql.append(" and d.status = ?");
            args.add(status);
        }
        Long count = jdbc.queryForObject(sql.toString(), Long.class, args.toArray());
        return count == null ? 0 : count;
    }

    public int transitionDelivery(UUID id, String fromStatus, String toStatus, Instant appointmentAt,
                                  String exceptionType, String remark) {
        return jdbc.update("update retail_delivery_install set status = ?, "
                        + "appointment_at = coalesce(?, appointment_at), "
                        + "delivered_at = case when ? = 'DELIVERING' then now() else delivered_at end, "
                        + "installed_at = case when ? = 'INSTALLING' then now() else installed_at end, "
                        + "signed_at = case when ? = 'SIGNED' then now() else signed_at end, "
                        + "exception_type = coalesce(?, exception_type), remark = coalesce(?, remark), "
                        + "updated_at = now() where id = ? and status = ?",
                toStatus, appointmentAt == null ? null : Timestamp.from(appointmentAt), toStatus, toStatus,
                toStatus, exceptionType, remark, id, fromStatus);
    }

    private static void appendFilters(StringBuilder sql, List<Object> args, List<UUID> visibleNodeIds,
                                      String status, UUID orderId) {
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
        if (status != null && !status.isBlank()) {
            sql.append(" and status = ?");
            args.add(status);
        }
        if (orderId != null) {
            sql.append(" and order_id = ?");
            args.add(orderId);
        }
    }

    private static RetailRecords.Outbound mapOutbound(ResultSet rs) throws SQLException {
        return new RetailRecords.Outbound(
                uuid(rs, "id"), rs.getString("outbound_no"), uuid(rs, "order_id"), uuid(rs, "node_id"),
                rs.getString("status"), rs.getString("carrier"), rs.getString("tracking_no"),
                instant(rs, "shipped_at"), instant(rs, "created_at"), instant(rs, "updated_at"));
    }

    private static RetailRecords.Delivery mapDelivery(ResultSet rs) throws SQLException {
        return new RetailRecords.Delivery(
                uuid(rs, "id"), uuid(rs, "outbound_id"), rs.getString("status"),
                instant(rs, "appointment_at"), instant(rs, "delivered_at"), instant(rs, "installed_at"),
                instant(rs, "signed_at"), rs.getString("exception_type"), rs.getString("remark"),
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
