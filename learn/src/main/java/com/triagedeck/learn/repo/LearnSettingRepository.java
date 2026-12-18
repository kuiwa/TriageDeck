package com.triagedeck.learn.repo;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.Optional;

import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

/** 学习中心全局设置（V20，ADR-0086）。 */
@Repository
public class LearnSettingRepository {

    private final NamedParameterJdbcTemplate jdbc;

    public LearnSettingRepository(NamedParameterJdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public Optional<String> findValue(String key) {
        return jdbc.query(
                "select value from learn_setting where key = :key",
                new MapSqlParameterSource("key", key),
                (rs, rowNum) -> rs.getString("value")).stream().findFirst();
    }

    public void upsert(String key, String value) {
        jdbc.update(
                "insert into learn_setting (key, value, updated_at) values (:key, :value, :now) "
                        + "on conflict (key) do update set value = excluded.value, "
                        + "updated_at = excluded.updated_at",
                new MapSqlParameterSource()
                        .addValue("key", key)
                        .addValue("value", value)
                        .addValue("now", Timestamp.from(Instant.now())));
    }
}
