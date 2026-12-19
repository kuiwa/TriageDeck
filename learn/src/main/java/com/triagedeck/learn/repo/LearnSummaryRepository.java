package com.triagedeck.learn.repo;

import java.sql.Date;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import com.triagedeck.learn.api.LearnStageReportTaskView;
import com.triagedeck.learn.api.LearnStageReportView;
import com.triagedeck.learn.api.LearnSummaryView;

import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class LearnSummaryRepository {

    private final NamedParameterJdbcTemplate jdbc;

    public LearnSummaryRepository(NamedParameterJdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public void upsertSummary(UUID taskId, String content, boolean degraded, String model, Instant now) {
        jdbc.update(
                "insert into learn_summary (task_id, content, degraded, model, created_at, updated_at) "
                        + "values (:taskId, :content, :degraded, :model, :now, :now) "
                        + "on conflict (task_id) do update "
                        + "set content = :content, degraded = :degraded, model = :model, updated_at = :now",
                new MapSqlParameterSource()
                        .addValue("taskId", taskId)
                        .addValue("content", content)
                        .addValue("degraded", degraded)
                        .addValue("model", model == null ? "" : model)
                        .addValue("now", Timestamp.from(now)));
    }

    public Optional<LearnSummaryView> findSummary(UUID taskId) {
        return jdbc.query(
                "select task_id, content, degraded, model, created_at from learn_summary "
                        + "where task_id = :taskId",
                new MapSqlParameterSource("taskId", taskId),
                (rs, rowNum) -> new LearnSummaryView(
                        rs.getObject("task_id", UUID.class),
                        rs.getString("content"),
                        rs.getBoolean("degraded"),
                        rs.getString("model"),
                        rs.getTimestamp("created_at").toInstant()))
                .stream().findFirst();
    }

    public boolean deleteSummary(UUID taskId) {
        return jdbc.update(
                "delete from learn_summary where task_id = :taskId",
                new MapSqlParameterSource("taskId", taskId)) > 0;
    }

    public boolean existsSummary(UUID taskId) {
        Integer count = jdbc.queryForObject(
                "select count(*) from learn_summary where task_id = :taskId",
                new MapSqlParameterSource("taskId", taskId),
                Integer.class);
        return count != null && count > 0;
    }

    public void insertStageReport(UUID id, String ownerSubject, UUID childId, LocalDate from,
                                  LocalDate to, int taskCount, String content, boolean degraded,
                                  Instant now) {
        jdbc.update(
                "insert into learn_stage_report "
                        + "(id, owner_subject, child_id, from_date, to_date, task_count, content, degraded, created_at) "
                        + "values (:id, :owner, :childId, :from, :to, :taskCount, :content, :degraded, :now)",
                new MapSqlParameterSource()
                        .addValue("id", id)
                        .addValue("owner", ownerSubject)
                        .addValue("childId", childId)
                        .addValue("from", Date.valueOf(from))
                        .addValue("to", Date.valueOf(to))
                        .addValue("taskCount", taskCount)
                        .addValue("content", content)
                        .addValue("degraded", degraded)
                        .addValue("now", Timestamp.from(now)));
    }

    public void linkTasks(UUID reportId, List<UUID> taskIds) {
        for (UUID taskId : taskIds) {
            jdbc.update(
                    "insert into learn_stage_report_task (report_id, task_id) values (:reportId, :taskId) "
                            + "on conflict do nothing",
                    new MapSqlParameterSource().addValue("reportId", reportId).addValue("taskId", taskId));
        }
    }

    public Optional<LearnStageReportView> findStageReport(UUID id, String ownerSubject) {
        return jdbc.query(
                "select id, child_id, from_date, to_date, task_count, content, degraded, created_at "
                        + "from learn_stage_report where id = :id and owner_subject = :owner",
                new MapSqlParameterSource().addValue("id", id).addValue("owner", ownerSubject),
                (rs, rowNum) -> stageReportView(rs)).stream().findFirst();
    }

    public List<LearnStageReportView> findStageReports(String ownerSubject, UUID childId,
                                                       int limit, int offset) {
        return jdbc.query(
                "select id, child_id, from_date, to_date, task_count, content, degraded, created_at "
                        + "from learn_stage_report "
                        + "where owner_subject = :owner "
                        + "  and (cast(:childId as uuid) is null or child_id = cast(:childId as uuid)) "
                        + "order by created_at desc, id desc limit :limit offset :offset",
                new MapSqlParameterSource()
                        .addValue("owner", ownerSubject)
                        .addValue("childId", childId)
                        .addValue("limit", limit)
                        .addValue("offset", offset),
                (rs, rowNum) -> stageReportView(rs));
    }

    public long countStageReports(String ownerSubject, UUID childId) {
        Long total = jdbc.queryForObject(
                "select count(*) from learn_stage_report "
                        + "where owner_subject = :owner "
                        + "  and (cast(:childId as uuid) is null or child_id = cast(:childId as uuid))",
                new MapSqlParameterSource().addValue("owner", ownerSubject).addValue("childId", childId),
                Long.class);
        return total == null ? 0L : total;
    }

    public List<UUID> findReportIdsForTasks(java.util.Collection<UUID> taskIds) {
        if (taskIds == null || taskIds.isEmpty()) {
            return List.of();
        }
        return jdbc.query(
                "select distinct report_id from learn_stage_report_task where task_id in (:taskIds)",
                new MapSqlParameterSource().addValue("taskIds", taskIds),
                (rs, rowNum) -> rs.getObject(1, UUID.class));
    }

    public void deleteStageReports(java.util.Collection<UUID> reportIds) {
        if (reportIds == null || reportIds.isEmpty()) {
            return;
        }
        jdbc.update("delete from learn_stage_report where id in (:ids)",
                new MapSqlParameterSource().addValue("ids", reportIds));
    }

    private LearnStageReportView stageReportView(java.sql.ResultSet rs) throws java.sql.SQLException {
        UUID id = rs.getObject("id", UUID.class);
        return new LearnStageReportView(
                id,
                rs.getObject("child_id", UUID.class),
                rs.getDate("from_date").toLocalDate(),
                rs.getDate("to_date").toLocalDate(),
                rs.getInt("task_count"),
                findStageReportTasks(id),
                rs.getString("content"),
                rs.getBoolean("degraded"),
                rs.getTimestamp("created_at").toInstant());
    }

    private List<LearnStageReportTaskView> findStageReportTasks(UUID reportId) {
        return jdbc.query(
                "select t.id, t.title, t.exam_date "
                        + "from learn_stage_report_task rt "
                        + "join learn_upload_task t on t.id = rt.task_id "
                        + "where rt.report_id = :reportId "
                        + "order by t.created_at, t.id",
                new MapSqlParameterSource("reportId", reportId),
                (rs, rowNum) -> new LearnStageReportTaskView(
                        rs.getObject("id", UUID.class),
                        rs.getString("title"),
                        rs.getObject("exam_date", LocalDate.class)));
    }
}
