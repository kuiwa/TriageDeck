package com.triagedeck.learn.repo;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

/** 结构化试卷文档与 OCR 图片裁剪资产（V19，ADR-0082 / 任务 159）。 */
@Repository
public class LearnExamRepository {

    public record DocumentRow(UUID imageId, String documentJson) {
    }

    public record AssetRow(UUID id, UUID imageId, String storagePath, double x, double y,
                           double w, double h, String caption) {
    }

    private final NamedParameterJdbcTemplate jdbc;

    public LearnExamRepository(NamedParameterJdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public void saveDocument(UUID taskId, UUID imageId, String documentJson, Instant now) {
        jdbc.update(
                "insert into learn_exam_document (id, task_id, image_id, document_json, created_at, updated_at) "
                        + "values (:id, :taskId, :imageId, :json, :now, :now) "
                        + "on conflict (task_id, image_id) do update set "
                        + "  document_json = excluded.document_json, updated_at = excluded.updated_at",
                new MapSqlParameterSource()
                        .addValue("id", UUID.randomUUID())
                        .addValue("taskId", taskId)
                        .addValue("imageId", imageId)
                        .addValue("json", documentJson)
                        .addValue("now", Timestamp.from(now)));
    }

    public List<DocumentRow> findDocuments(UUID taskId) {
        return jdbc.query(
                "select d.image_id, d.document_json from learn_exam_document d "
                        + "join learn_task_image i on i.id = d.image_id "
                        + "where d.task_id = :taskId order by i.ordinal",
                new MapSqlParameterSource("taskId", taskId),
                (rs, rowNum) -> new DocumentRow(rs.getObject("image_id", UUID.class),
                        rs.getString("document_json")));
    }

    public Optional<DocumentRow> findDocument(UUID taskId, UUID imageId) {
        return jdbc.query(
                "select image_id, document_json from learn_exam_document "
                        + "where task_id = :taskId and image_id = :imageId",
                new MapSqlParameterSource().addValue("taskId", taskId).addValue("imageId", imageId),
                (rs, rowNum) -> new DocumentRow(rs.getObject("image_id", UUID.class),
                        rs.getString("document_json"))).stream().findFirst();
    }

    public void deleteDocument(UUID taskId, UUID imageId) {
        jdbc.update("delete from learn_exam_document where task_id = :taskId and image_id = :imageId",
                new MapSqlParameterSource().addValue("taskId", taskId).addValue("imageId", imageId));
    }

    public void insertAsset(UUID id, UUID taskId, UUID imageId, String storagePath,
                            double x, double y, double w, double h, String caption, Instant now) {
        jdbc.update(
                "insert into learn_exam_asset "
                        + "(id, task_id, image_id, storage_path, x, y, w, h, caption, created_at) "
                        + "values (:id, :taskId, :imageId, :path, :x, :y, :w, :h, :caption, :now)",
                new MapSqlParameterSource()
                        .addValue("id", id)
                        .addValue("taskId", taskId)
                        .addValue("imageId", imageId)
                        .addValue("path", storagePath)
                        .addValue("x", x)
                        .addValue("y", y)
                        .addValue("w", w)
                        .addValue("h", h)
                        .addValue("caption", caption == null ? "" : caption)
                        .addValue("now", Timestamp.from(now)));
    }

    public List<AssetRow> findAssets(UUID taskId) {
        return jdbc.query(
                "select id, image_id, storage_path, x, y, w, h, caption from learn_exam_asset "
                        + "where task_id = :taskId",
                new MapSqlParameterSource("taskId", taskId),
                (rs, rowNum) -> assetRow(rs));
    }

    public List<AssetRow> findAssetsByImage(UUID taskId, UUID imageId) {
        return jdbc.query(
                "select id, image_id, storage_path, x, y, w, h, caption from learn_exam_asset "
                        + "where task_id = :taskId and image_id = :imageId",
                new MapSqlParameterSource().addValue("taskId", taskId).addValue("imageId", imageId),
                (rs, rowNum) -> assetRow(rs));
    }

    private static AssetRow assetRow(java.sql.ResultSet rs) throws java.sql.SQLException {
        return new AssetRow(rs.getObject("id", UUID.class),
                rs.getObject("image_id", UUID.class), rs.getString("storage_path"),
                rs.getDouble("x"), rs.getDouble("y"), rs.getDouble("w"), rs.getDouble("h"),
                rs.getString("caption"));
    }

    public Optional<AssetRow> findAsset(UUID taskId, UUID assetId) {
        return jdbc.query(
                "select id, image_id, storage_path, x, y, w, h, caption from learn_exam_asset "
                        + "where task_id = :taskId and id = :assetId",
                new MapSqlParameterSource().addValue("taskId", taskId).addValue("assetId", assetId),
                (rs, rowNum) -> assetRow(rs)).stream().findFirst();
    }

    public void deleteAssetsByImage(UUID taskId, UUID imageId) {
        jdbc.update("delete from learn_exam_asset where task_id = :taskId and image_id = :imageId",
                new MapSqlParameterSource().addValue("taskId", taskId).addValue("imageId", imageId));
    }

    public void deleteAssetsByTask(UUID taskId) {
        jdbc.update("delete from learn_exam_asset where task_id = :taskId",
                new MapSqlParameterSource("taskId", taskId));
    }
}
