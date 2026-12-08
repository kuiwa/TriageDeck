package com.triagedeck.alert.weather;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

import com.fasterxml.jackson.databind.JsonNode;

/**
 * 天气观测快照持久化（02b-contract.md §2.8）。
 * collectionId 唯一索引承担逻辑幂等：同一采集轮次重试（新 Kafka offset、相同 collectionId）
 * 冲突时不插入，调用方据此跳过，避免重复入库与重复计数。
 */
@Repository
public class WeatherObservationRepository {

    private static final String INSERT_SQL = """
            insert into weather_observation (id, collection_id, source, location_key, observed_at, collected_at, payload, created_at)
            values (:id, :collectionId, :source, :locationKey, :observedAt, :collectedAt, :payload::jsonb, now())
            on conflict (collection_id) do nothing
            """;

    private static final String FIND_RANGE_SQL = """
            select observed_at, payload::text as payload
            from weather_observation
            where location_key = :locationKey
              and observed_at >= :from
              and observed_at < :to
            order by observed_at asc
            limit 500
            """;

    private final NamedParameterJdbcTemplate jdbc;

    public WeatherObservationRepository(NamedParameterJdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /**
     * 幂等插入观测快照。
     * @return {@code true} 新插入；{@code false} collectionId 已存在（重复采集轮次，跳过）
     */
    public boolean insertIfAbsent(String collectionId, String source, String locationKey, Instant observedAt,
            Instant collectedAt, JsonNode payload) {
        MapSqlParameterSource params = new MapSqlParameterSource()
                .addValue("id", UUID.randomUUID())
                .addValue("collectionId", collectionId)
                .addValue("source", source)
                .addValue("locationKey", locationKey)
                .addValue("observedAt", Timestamp.from(observedAt))
                .addValue("collectedAt", Timestamp.from(collectedAt))
                .addValue("payload", payload == null ? "{}" : payload.toString());
        return jdbc.update(INSERT_SQL, params) > 0;
    }

    /** 查询某城市在时间窗内的观测（升序，最多 500 条），供温度曲线使用。 */
    public List<StoredObservation> findBetween(String locationKey, Instant from, Instant to) {
        MapSqlParameterSource params = new MapSqlParameterSource()
                .addValue("locationKey", locationKey)
                .addValue("from", Timestamp.from(from))
                .addValue("to", Timestamp.from(to));
        return jdbc.query(FIND_RANGE_SQL, params, (rs, rowNum) -> new StoredObservation(
                rs.getTimestamp("observed_at").toInstant(),
                rs.getString("payload")));
    }

    /** 观测快照行：时间 + 原始 payload JSON 文本（由调用方解析指标与等级）。 */
    public record StoredObservation(Instant observedAt, String payload) {
    }
}
