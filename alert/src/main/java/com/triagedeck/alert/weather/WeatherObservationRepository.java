package com.triagedeck.alert.weather;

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
                .addValue("observedAt", observedAt)
                .addValue("collectedAt", collectedAt)
                .addValue("payload", payload == null ? "{}" : payload.toString());
        return jdbc.update(INSERT_SQL, params) > 0;
    }

    /**
     * 查指定地点最近 N 条观测的 payload（供自动恢复判断连续成功采集）。
     * 仅返回成功写入的观测；采集失败/解析失败不会留下记录，天然中断连续确认。
     */
    public List<String> findRecentPayloadsByLocation(String locationKey, int limit) {
        return jdbc.queryForList(
                "select payload from weather_observation where location_key = :locationKey order by collected_at desc limit :limit",
                new MapSqlParameterSource("locationKey", locationKey).addValue("limit", limit), String.class);
    }
}
