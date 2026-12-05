package com.triagedeck.alert.repo;

import com.triagedeck.alert.domain.AlertHistoryQuery;
import com.triagedeck.alert.domain.AlertHistoryRow;
import com.triagedeck.alert.domain.Severity;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public class AlertHistoryRepository {

    private static final String CLEAR_SQL = """
            with moved as (
              insert into alerts_history (
                id, fingerprint, source, type, resource_id, event_code, severity,
                message, first_seen_at, last_seen_at, occurrence_count,
                latest_payload, latest_event_id, created_at, updated_at,
                cleared_at, cleared_by, cleared_reason, clear_mode
              )
              select a.id, a.fingerprint, a.source, a.type, a.resource_id, a.event_code, a.severity,
                     a.message, a.first_seen_at, a.last_seen_at, a.occurrence_count,
                     a.latest_payload, a.latest_event_id, a.created_at, a.updated_at,
                     now(), :clearedBy, :clearedReason, :clearMode
              from alerts_active a
              where a.id = :id
              on conflict (id) do nothing
              returning id
            )
            delete from alerts_active a using moved m where a.id = m.id
            returning a.id, a.fingerprint, a.severity, a.source, a.type,
                      a.resource_id, a.occurrence_count, now() as cleared_at
            """;

    /** 清除时需要的快照字段，用于在事务提交后发 `alert.cleared`（02b-contract §6.3）。 */
    public record ClearedAlert(
            UUID id,
            String fingerprint,
            String severity,
            String source,
            String type,
            String resourceId,
            int occurrenceCount,
            Instant clearedAt) {
    }

    private static final String EXISTS_BY_ID_SQL =
            "SELECT count(*) FROM alerts_history WHERE id = :id";

    private static final String FIND_SQL = """
            SELECT id, severity, source, type, resource_id, event_code, message,
                   first_seen_at, last_seen_at, occurrence_count, fingerprint,
                   cleared_at, cleared_by, cleared_reason, clear_mode
            FROM alerts_history
            """;

    private static final String COUNT_SQL = "SELECT COUNT(*) FROM alerts_history ";

    private final NamedParameterJdbcTemplate jdbc;

    public AlertHistoryRepository(NamedParameterJdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /**
     * Atomically moves the active alert to history (LLD 02-alert §3.2).
     * Returns the moved row's snapshot when a row was moved; empty when nothing moved
     * (id absent from active or already present in history).
     */
    public Optional<ClearedAlert> clear(UUID id, String actor, String reason, String clearMode) {
        MapSqlParameterSource params = new MapSqlParameterSource()
                .addValue("id", id)
                .addValue("clearedBy", actor != null && !actor.isBlank() ? actor : "SYSTEM")
                .addValue("clearedReason", reason)
                .addValue("clearMode", clearMode);

        List<ClearedAlert> moved = jdbc.query(CLEAR_SQL, params,
                (rs, rowNum) -> new ClearedAlert(
                        rs.getObject("id", UUID.class),
                        rs.getString("fingerprint"),
                        rs.getString("severity"),
                        rs.getString("source"),
                        rs.getString("type"),
                        rs.getString("resource_id"),
                        rs.getInt("occurrence_count"),
                        rs.getTimestamp("cleared_at").toInstant()));
        return moved.stream().findFirst();
    }

    public boolean existsById(UUID id) {
        Long count = jdbc.queryForObject(EXISTS_BY_ID_SQL,
                new MapSqlParameterSource("id", id), Long.class);
        return count != null && count > 0;
    }

    /** 历史告警总数（与 {@link #find} 共用同一 WHERE 构造，避免两处条件漂移）。 */
    public long count(AlertHistoryQuery query) {
        MapSqlParameterSource params = new MapSqlParameterSource();
        String where = buildWhere(query, params);
        Long total = jdbc.queryForObject(COUNT_SQL + where, params, Long.class);
        return total == null ? 0L : total;
    }

    /** 历史告警当前页；排序固定 {@code cleared_at DESC, id DESC}（I-AL-5）。 */
    public List<AlertHistoryRow> find(AlertHistoryQuery query, int limit, int offset) {
        MapSqlParameterSource params = new MapSqlParameterSource();
        String where = buildWhere(query, params);
        params.addValue("size", limit);
        params.addValue("offset", offset);
        String sql = FIND_SQL + where + "ORDER BY cleared_at DESC, id DESC LIMIT :size OFFSET :offset";
        return jdbc.query(sql, params, AlertHistoryRepository::mapRow);
    }

    private static String buildWhere(AlertHistoryQuery query, MapSqlParameterSource params) {
        StringBuilder where = new StringBuilder("WHERE 1=1 ");
        if (query == null) {
            return where.toString();
        }
        if (query.severity() != null) {
            where.append("AND severity = :severity ");
            params.addValue("severity", query.severity().name());
        }
        if (query.source() != null) {
            where.append("AND source = :source ");
            params.addValue("source", query.source());
        }
        if (query.clearedBy() != null) {
            where.append("AND cleared_by = :clearedBy ");
            params.addValue("clearedBy", query.clearedBy());
        }
        if (query.keyword() != null) {
            where.append("AND message LIKE :keyword ");
            params.addValue("keyword", "%" + query.keyword() + "%");
        }
        // from/to 作用于 cleared_at。必须绑定时间类型：字符串直接绑定 timestamptz 会 500。
        if (query.clearedAtFrom() != null) {
            where.append("AND cleared_at >= :from ");
            params.addValue("from", Timestamp.from(query.clearedAtFrom()));
        }
        if (query.clearedAtTo() != null) {
            where.append("AND cleared_at <= :to ");
            params.addValue("to", Timestamp.from(query.clearedAtTo()));
        }
        return where.toString();
    }

    private static AlertHistoryRow mapRow(ResultSet rs, int rowNum) throws SQLException {
        return new AlertHistoryRow(
                UUID.fromString(rs.getString("id")),
                Severity.valueOf(rs.getString("severity")),
                rs.getString("source"),
                rs.getString("type"),
                rs.getString("resource_id"),
                rs.getString("event_code"),
                rs.getString("message"),
                rs.getTimestamp("first_seen_at").toInstant(),
                rs.getTimestamp("last_seen_at").toInstant(),
                rs.getLong("occurrence_count"),
                rs.getString("fingerprint"),
                rs.getTimestamp("cleared_at").toInstant(),
                rs.getString("cleared_by"),
                rs.getString("cleared_reason"),
                rs.getString("clear_mode"));
    }
}
