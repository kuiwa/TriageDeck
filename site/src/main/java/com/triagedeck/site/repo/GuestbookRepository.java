package com.triagedeck.site.repo;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import com.triagedeck.site.api.GuestbookMessageView;

import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class GuestbookRepository {

    private final NamedParameterJdbcTemplate jdbc;

    public GuestbookRepository(NamedParameterJdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public void insert(UUID id, String author, String authorSubject, String content, Instant createdAt) {
        jdbc.update(
                "insert into guestbook_message (id, author, author_subject, content, created_at) "
                        + "values (:id, :author, :authorSubject, :content, :createdAt)",
                new MapSqlParameterSource()
                        .addValue("id", id)
                        .addValue("author", author)
                        .addValue("authorSubject", authorSubject)
                        .addValue("content", content)
                        .addValue("createdAt", Timestamp.from(createdAt)));
    }

    public List<GuestbookMessageView> findPage(int limit, int offset) {
        return jdbc.query(
                "select id, author, content, created_at from guestbook_message "
                        + "order by created_at desc, id desc limit :limit offset :offset",
                new MapSqlParameterSource()
                        .addValue("limit", limit)
                        .addValue("offset", offset),
                (rs, rowNum) -> new GuestbookMessageView(
                        rs.getObject("id", UUID.class),
                        rs.getString("author"),
                        rs.getString("content"),
                        rs.getTimestamp("created_at").toInstant()));
    }

    public long count() {
        Long total = jdbc.queryForObject(
                "select count(*) from guestbook_message",
                new MapSqlParameterSource(),
                Long.class);
        return total == null ? 0L : total;
    }
}
