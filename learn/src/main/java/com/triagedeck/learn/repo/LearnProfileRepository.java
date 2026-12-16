package com.triagedeck.learn.repo;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

import com.triagedeck.learn.api.LearnProfileView;

import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class LearnProfileRepository {

    private final NamedParameterJdbcTemplate jdbc;

    public LearnProfileRepository(NamedParameterJdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public Optional<LearnProfileView> find(String subject) {
        List<LearnProfileView> rows = jdbc.query(
                "select subject, display_name, role from learn_profile where subject = :subject",
                new MapSqlParameterSource("subject", subject),
                (rs, rowNum) -> new LearnProfileView(rs.getString(1), rs.getString(2), rs.getString(3), true));
        return rows.stream().findFirst();
    }

    public void upsert(String subject, String displayName, String role, Instant now) {
        jdbc.update(
                "insert into learn_profile (subject, display_name, role, created_at, updated_at) "
                        + "values (:subject, :displayName, :role, :now, :now) "
                        + "on conflict (subject) do update "
                        + "set display_name = :displayName, role = :role, updated_at = :now",
                new MapSqlParameterSource()
                        .addValue("subject", subject)
                        .addValue("displayName", displayName)
                        .addValue("role", role)
                        .addValue("now", java.sql.Timestamp.from(now)));
    }
}
