package com.triagedeck.retail.repo;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import com.triagedeck.retail.domain.RetailRecords;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class RetailErpRepository {

    private final JdbcTemplate jdbc;

    public RetailErpRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public void insertOutbox(UUID aggregateId, String aggregateType, String eventType, String payloadJson) {
        jdbc.update("insert into retail_erp_outbox "
                + "(id, aggregate_type, aggregate_id, event_type, payload, status) "
                + "values (?, ?, ?, ?, ?::jsonb, 'PENDING') "
                + "on conflict (aggregate_type, aggregate_id, event_type) do nothing",
                UUID.randomUUID(), aggregateType, aggregateId, eventType, payloadJson);
    }

    public List<RetailRecords.Outbox> findOutbox(int limit, int offset) {
        return jdbc.query("select id, aggregate_type, aggregate_id, event_type, payload::text as payload, "
                        + "status, retry_count, next_retry_at, last_error, created_at, updated_at "
                        + "from retail_erp_outbox order by created_at desc, id limit ? offset ?",
                (rs, n) -> mapOutbox(rs), limit, offset);
    }

    public long countOutbox() {
        Long count = jdbc.queryForObject("select count(*) from retail_erp_outbox", Long.class);
        return count == null ? 0 : count;
    }

    public List<RetailRecords.Outbox> findDeliverable(int limit) {
        return jdbc.query("select id, aggregate_type, aggregate_id, event_type, payload::text as payload, "
                        + "status, retry_count, next_retry_at, last_error, created_at, updated_at "
                        + "from retail_erp_outbox where status in ('PENDING','RETRY') "
                        + "and (next_retry_at is null or next_retry_at <= now()) "
                        + "order by created_at limit ?",
                (rs, n) -> mapOutbox(rs), limit);
    }

    public Optional<RetailRecords.Outbox> findOutboxById(UUID id) {
        return jdbc.query("select id, aggregate_type, aggregate_id, event_type, payload::text as payload, "
                        + "status, retry_count, next_retry_at, last_error, created_at, updated_at "
                        + "from retail_erp_outbox where id = ?",
                (rs, n) -> mapOutbox(rs), id).stream().findFirst();
    }

    public int markSent(UUID id) {
        return jdbc.update("update retail_erp_outbox set status = 'SENT', updated_at = now() "
                + "where id = ? and status in ('PENDING','RETRY')", id);
    }

    public int markFailed(UUID id, int retryCount, String lastError, Instant nextRetryAt, boolean dead) {
        return jdbc.update("update retail_erp_outbox set status = ?, retry_count = ?, last_error = ?, "
                        + "next_retry_at = ?, updated_at = now() where id = ?",
                dead ? "DEAD" : "RETRY", retryCount, lastError, nextRetryAt == null ? null : Timestamp.from(nextRetryAt), id);
    }

    public void insertReceipt(UUID outboxId, String aggregateType, UUID aggregateId, String eventType, String payload) {
        jdbc.update("insert into retail_local_erp_receipt "
                + "(id, outbox_id, aggregate_type, aggregate_id, event_type, payload) "
                + "values (?, ?, ?, ?, ?, ?::jsonb)",
                UUID.randomUUID(), outboxId, aggregateType, aggregateId, eventType, payload);
    }

    public List<RetailRecords.ErpReceipt> findReceipts(int limit, int offset) {
        return jdbc.query("select id, outbox_id, aggregate_type, aggregate_id, event_type, payload::text as payload, "
                        + "received_at from retail_local_erp_receipt order by received_at desc, id limit ? offset ?",
                (rs, n) -> new RetailRecords.ErpReceipt(
                        uuid(rs, "id"), uuid(rs, "outbox_id"), rs.getString("aggregate_type"),
                        uuid(rs, "aggregate_id"), rs.getString("event_type"), rs.getString("payload"),
                        instant(rs, "received_at")), limit, offset);
    }

    public long countReceipts() {
        Long count = jdbc.queryForObject("select count(*) from retail_local_erp_receipt", Long.class);
        return count == null ? 0 : count;
    }

    private static RetailRecords.Outbox mapOutbox(ResultSet rs) throws SQLException {
        return new RetailRecords.Outbox(
                uuid(rs, "id"), rs.getString("aggregate_type"), uuid(rs, "aggregate_id"),
                rs.getString("event_type"), rs.getString("payload"), rs.getString("status"),
                rs.getInt("retry_count"), instant(rs, "next_retry_at"), rs.getString("last_error"),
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
