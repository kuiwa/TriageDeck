package com.triagedeck.learn.repo;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

/**
 * 教材文档解析任务（ADR-0041）。
 *
 * <p>与上传任务一样按 JWT subject 归属：管理员各自看到自己的任务，删除也只删自己的。
 * 草稿以 JSON 文本存储，结构与导入请求一致，前端可直接回填。</p>
 */
@Repository
public class LearnTextbookJobRepository {

    /** 任务行（含磁盘路径与草稿，仅在服务内部流转）。 */
    public record JobRow(
            UUID id,
            String ownerSubject,
            String fileName,
            String contentType,
            long byteSize,
            String storagePath,
            String status,
            int progress,
            String message,
            String draftJson,
            String warningsJson,
            String referenceName,
            String referencePath,
            Instant createdAt,
            Instant updatedAt) {
    }

    private final NamedParameterJdbcTemplate jdbc;

    public LearnTextbookJobRepository(NamedParameterJdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public void insert(UUID id, String ownerSubject, String fileName, String contentType,
                       long byteSize, String storagePath, String referenceName,
                       String referencePath, Instant now) {
        jdbc.update(
                "insert into learn_textbook_job "
                        + "(id, owner_subject, file_name, content_type, byte_size, storage_path, "
                        + " reference_name, reference_path, "
                        + " status, progress, message, warnings_json, created_at, updated_at) "
                        + "values (:id, :owner, :fileName, :contentType, :byteSize, :storagePath, "
                        + " :referenceName, :referencePath, 'PENDING', 0, '', '[]', :now, :now)",
                new MapSqlParameterSource()
                        .addValue("id", id)
                        .addValue("owner", ownerSubject)
                        .addValue("fileName", fileName)
                        .addValue("contentType", contentType == null ? "" : contentType)
                        .addValue("byteSize", byteSize)
                        .addValue("storagePath", storagePath)
                        .addValue("referenceName", referenceName == null ? "" : referenceName)
                        .addValue("referencePath", referencePath == null ? "" : referencePath)
                        .addValue("now", Timestamp.from(now)));
    }

    public void updateState(UUID id, String status, int progress, String message, Instant now) {
        jdbc.update(
                "update learn_textbook_job set status = :status, progress = :progress, "
                        + "message = :message, updated_at = :now where id = :id",
                new MapSqlParameterSource()
                        .addValue("id", id)
                        .addValue("status", status)
                        .addValue("progress", progress)
                        .addValue("message", truncate(message, 500))
                        .addValue("now", Timestamp.from(now)));
    }

    public void updateReady(UUID id, String draftJson, String warningsJson, Instant now) {
        jdbc.update(
                "update learn_textbook_job set status = 'READY', progress = 100, message = '', "
                        + "draft_json = :draft, warnings_json = :warnings, updated_at = :now "
                        + "where id = :id",
                new MapSqlParameterSource()
                        .addValue("id", id)
                        .addValue("draft", draftJson)
                        .addValue("warnings", warningsJson == null ? "[]" : warningsJson)
                        .addValue("now", Timestamp.from(now)));
    }

    public Optional<JobRow> find(UUID id, String ownerSubject) {
        return jdbc.query(
                "select * from learn_textbook_job where id = :id and owner_subject = :owner",
                new MapSqlParameterSource().addValue("id", id).addValue("owner", ownerSubject),
                (rs, rowNum) -> jobRow(rs)).stream().findFirst();
    }

    /** 后台线程按 id 取行（已在建任务时校验过归属）。 */
    public Optional<JobRow> find(UUID id) {
        return jdbc.query("select * from learn_textbook_job where id = :id",
                new MapSqlParameterSource("id", id),
                (rs, rowNum) -> jobRow(rs)).stream().findFirst();
    }

    public List<JobRow> findRecent(String ownerSubject, int limit) {
        return jdbc.query(
                "select * from learn_textbook_job where owner_subject = :owner "
                        + "order by created_at desc limit :limit",
                new MapSqlParameterSource().addValue("owner", ownerSubject).addValue("limit", limit),
                (rs, rowNum) -> jobRow(rs));
    }

    public boolean delete(UUID id, String ownerSubject) {
        return jdbc.update(
                "delete from learn_textbook_job where id = :id and owner_subject = :owner",
                new MapSqlParameterSource().addValue("id", id).addValue("owner", ownerSubject)) > 0;
    }

    /** 服务重启后把停滞的解析任务置为失败，避免前端一直轮询。 */
    public int failStaleParsing(Instant cutoff) {
        return jdbc.update(
                "update learn_textbook_job set status = 'FAILED', progress = 0, "
                        + "message = '解析被重启中断，请重新上传', updated_at = now() "
                        + "where status in ('PENDING', 'PARSING') and updated_at < :cutoff",
                new MapSqlParameterSource("cutoff", Timestamp.from(cutoff)));
    }

    private static JobRow jobRow(ResultSet rs) throws SQLException {
        return new JobRow(
                rs.getObject("id", UUID.class),
                rs.getString("owner_subject"),
                rs.getString("file_name"),
                rs.getString("content_type"),
                rs.getLong("byte_size"),
                rs.getString("storage_path"),
                rs.getString("status"),
                rs.getInt("progress"),
                rs.getString("message"),
                rs.getString("draft_json"),
                rs.getString("warnings_json"),
                rs.getString("reference_name"),
                rs.getString("reference_path"),
                rs.getTimestamp("created_at").toInstant(),
                rs.getTimestamp("updated_at").toInstant());
    }

    private static String truncate(String value, int max) {
        if (value == null) {
            return "";
        }
        return value.length() <= max ? value : value.substring(0, max);
    }
}
