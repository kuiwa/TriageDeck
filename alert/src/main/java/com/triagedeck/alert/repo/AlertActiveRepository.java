package com.triagedeck.alert.repo;

import com.triagedeck.alert.domain.AlertQuery;
import com.triagedeck.alert.domain.AlertRow;
import com.triagedeck.alert.domain.AlertSlice;
import com.triagedeck.alert.domain.Severity;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

@Repository
public class AlertActiveRepository {

    private static final String FIND_ACTIVE_SQL =
            "SELECT id, severity, source, type, resource_id, event_code, message, "
            + "first_seen_at, last_seen_at, occurrence_count, fingerprint "
            + "FROM alerts_active ";

    private static final String FIND_BY_ID_SQL = FIND_ACTIVE_SQL + "WHERE id = :id";

    private static final String COUNT_SQL = "SELECT COUNT(*) FROM alerts_active ";

    private final NamedParameterJdbcTemplate jdbc;

    public AlertActiveRepository(NamedParameterJdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /** 活动告警当前页；排序固定 {@code severity_rank DESC, last_seen_at DESC, id DESC}（I-AL-5）。 */
    public AlertSlice findActive(AlertQuery query, int page, int size) {
        MapSqlParameterSource params = new MapSqlParameterSource();
        String where = buildWhere(query, params);
        Long total = jdbc.queryForObject(COUNT_SQL + where, params, Long.class);

        params.addValue("size", size);
        params.addValue("offset", page * size);
        String dataSql = FIND_ACTIVE_SQL + where
                + "ORDER BY severity_rank DESC, last_seen_at DESC, id DESC LIMIT :size OFFSET :offset";
        List<AlertRow> items = jdbc.query(dataSql, params, AlertActiveRepository::mapRow);
        return new AlertSlice(items, total == null ? 0L : total);
    }

    public Optional<AlertRow> findById(UUID id) {
        List<AlertRow> rows = jdbc.query(FIND_BY_ID_SQL,
                new MapSqlParameterSource("id", id), AlertActiveRepository::mapRow);
        return rows.stream().findFirst();
    }

    public int updateWeatherDailySeverity(UUID alertId, Severity severity) {
        return jdbc.update(
                "UPDATE alerts_active SET severity = :severity "
                        + "WHERE id = :id AND source = 'OPEN_METEO' AND type = 'WEATHER' "
                        + "AND event_code ~ '^WEATHER_DAILY_[0-9]{8}$'",
                new MapSqlParameterSource("id", alertId).addValue("severity", severity.name()));
    }

    public List<AlertRow> findWeatherDailyBefore(String currentEventCode) {
        return jdbc.query(
                FIND_ACTIVE_SQL
                        + "WHERE source = 'OPEN_METEO' AND type = 'WEATHER' "
                        + "AND event_code ~ '^WEATHER_DAILY_[0-9]{8}$' "
                        + "AND event_code < :currentEventCode "
                        + "ORDER BY event_code ASC",
                new MapSqlParameterSource("currentEventCode", currentEventCode), AlertActiveRepository::mapRow);
    }

    /** 按 severity 聚合活动告警数；缺省等级补 0。 */
    public Map<Severity, Long> countBySeverity() {
        List<Object[]> rows = jdbc.query(
                "SELECT severity, COUNT(*) FROM alerts_active GROUP BY severity",
                new MapSqlParameterSource(),
                (rs, rowNum) -> new Object[]{Severity.valueOf(rs.getString("severity")), rs.getLong(2)});
        Map<Severity, Long> result = new EnumMap<>(Severity.class);
        for (Severity s : Severity.values()) {
            result.put(s, 0L);
        }
        for (Object[] row : rows) {
            result.put((Severity) row[0], (Long) row[1]);
        }
        return result;
    }

    private static String buildWhere(AlertQuery query, MapSqlParameterSource params) {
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
        if (query.keyword() != null) {
            where.append("AND message LIKE :keyword ");
            params.addValue("keyword", "%" + query.keyword() + "%");
        }
        // from/to 作用于 last_seen_at（契约 #1）
        if (query.lastSeenFrom() != null) {
            where.append("AND last_seen_at >= :from ");
            params.addValue("from", Timestamp.from(query.lastSeenFrom()));
        }
        if (query.lastSeenTo() != null) {
            where.append("AND last_seen_at <= :to ");
            params.addValue("to", Timestamp.from(query.lastSeenTo()));
        }
        return where.toString();
    }

    private static AlertRow mapRow(ResultSet rs, int rowNum) throws SQLException {
        return new AlertRow(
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
                rs.getString("fingerprint"));
    }
}
