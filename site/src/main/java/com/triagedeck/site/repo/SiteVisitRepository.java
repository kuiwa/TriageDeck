package com.triagedeck.site.repo;

import java.time.LocalDate;
import java.util.List;

import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

/** 站点访问计数的 PostgreSQL 日聚合读写。 */
@Repository
public class SiteVisitRepository {

    private final NamedParameterJdbcTemplate jdbc;

    public SiteVisitRepository(NamedParameterJdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /** 单语句原子自增，返回当天最新计数。 */
    public long increment(LocalDate visitDate) {
        Long visits = jdbc.queryForObject(
                "insert into site_visit (visit_date, visits) values (:visitDate, 1) "
                        + "on conflict (visit_date) do update "
                        + "set visits = site_visit.visits + 1, updated_at = now() "
                        + "returning visits",
                new MapSqlParameterSource("visitDate", visitDate),
                Long.class);
        return visits == null ? 0L : visits;
    }

    public long find(LocalDate visitDate) {
        List<Long> rows = jdbc.query(
                "select visits from site_visit where visit_date = :visitDate",
                new MapSqlParameterSource("visitDate", visitDate),
                (rs, rowNum) -> rs.getLong(1));
        return rows.isEmpty() ? 0L : rows.get(0);
    }

    public long total() {
        Long total = jdbc.queryForObject(
                "select coalesce(sum(visits), 0) from site_visit",
                new MapSqlParameterSource(),
                Long.class);
        return total == null ? 0L : total;
    }
}
