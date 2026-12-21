package com.triagedeck.learn.repo;

import java.math.BigDecimal;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import com.triagedeck.learn.api.LearnAnnotationView;
import com.triagedeck.learn.api.LearnImageView;
import com.triagedeck.learn.api.LearnTaskSummaryView;

import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class LearnTaskRepository {

    /** 任务行（含归属与状态），供服务层做所有权与状态机判断。 */
    public record TaskRow(
            UUID id,
            String ownerSubject,
            UUID childId,
            UUID gradeId,
            Integer unitNo,
            String unitLabel,
            LocalDate examDate,
            String title,
            String status,
            int progress,
            int imageCount,
            int analysisCount,
            boolean deprecated,
            String errorMessage,
            String note,
            String recognizePromptExtra,
            String recognizePromptUsed,
            Instant createdAt,
            Instant updatedAt) {
    }

    /** 图片行（含磁盘相对路径，不对外暴露）。 */
    public record ImageRow(
            UUID id,
            UUID taskId,
            int ordinal,
            String fileName,
            String contentType,
            long byteSize,
            String storagePath,
            Instant analyzedAt) {
    }

    /** 单图诊断快照（V11，ADR-0054）。 */
    public record ImageDiagnosticsRow(
            UUID imageId,
            int ordinal,
            String fileName,
            String rawText,
            int markerCount,
            int ocrBlockCount,
            int droppedCount,
            int ocrGroupCount,
            int candidateCount,
            int redClusterCount,
            String ocrBlocksJson,
            String redClustersJson,
            String pipelineNote) {
    }

    /** 任务级诊断计数汇总，用于识别统计里的 OCR/候选/遗漏比例。 */
    public record DiagnosticsSummary(
            int markerCount,
            int ocrBlockCount,
            int droppedCount,
            int ocrGroupCount,
            int candidateCount,
            int redClusterCount) {
        public static final DiagnosticsSummary EMPTY = new DiagnosticsSummary(0, 0, 0, 0, 0, 0);
    }

    private final NamedParameterJdbcTemplate jdbc;

    public LearnTaskRepository(NamedParameterJdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public void insertTask(UUID id, String ownerSubject, UUID childId, UUID gradeId,
                           Integer unitNo, String unitLabel, LocalDate examDate, String title,
                           Instant now) {
        jdbc.update(
                "insert into learn_upload_task "
                        + "(id, owner_subject, child_id, grade_id, unit_no, unit_label, exam_date, title, "
                        + " status, progress, image_count, error_message, created_at, updated_at) "
                        + "values (:id, :owner, :childId, :gradeId, :unitNo, :unitLabel, :examDate, :title, "
                        + " 'PENDING', 0, 0, '', :now, :now)",
                new MapSqlParameterSource()
                        .addValue("id", id)
                        .addValue("owner", ownerSubject)
                        .addValue("childId", childId)
                        .addValue("gradeId", gradeId)
                        .addValue("unitNo", unitNo)
                        .addValue("unitLabel", unitLabel == null ? "" : unitLabel)
                        .addValue("examDate", java.sql.Date.valueOf(examDate))
                        .addValue("title", title)
                        .addValue("now", Timestamp.from(now)));
    }

    public Optional<TaskRow> findTask(UUID id, String ownerSubject) {
        return jdbc.query(
                "select * from learn_upload_task where id = :id and owner_subject = :owner",
                new MapSqlParameterSource().addValue("id", id).addValue("owner", ownerSubject),
                (rs, rowNum) -> taskRow(rs)).stream().findFirst();
    }

    /** 删除孩子档案前收集其全部任务 id，用于删除落盘图片目录（ADR-0069 #114）。 */
    public List<UUID> findTaskIdsByChild(UUID childId) {
        return jdbc.query(
                "select id from learn_upload_task where child_id = :childId",
                new MapSqlParameterSource("childId", childId),
                (rs, rowNum) -> rs.getObject(1, UUID.class));
    }

    public List<UUID> findTaskIdsByGrade(UUID childId, UUID gradeId) {
        return jdbc.query(
                "select id from learn_upload_task where child_id = :childId and grade_id = :gradeId",
                new MapSqlParameterSource()
                        .addValue("childId", childId)
                        .addValue("gradeId", gradeId),
                (rs, rowNum) -> rs.getObject(1, UUID.class));
    }

    public void deleteTaskIds(Collection<UUID> ids) {
        if (ids == null || ids.isEmpty()) {
            return;
        }
        jdbc.update("delete from learn_upload_task where id in (:ids)",
                new MapSqlParameterSource().addValue("ids", ids));
    }

    public List<TaskRow> findTasks(Collection<UUID> ids, String ownerSubject) {
        if (ids == null || ids.isEmpty()) {
            return List.of();
        }
        return jdbc.query(
                "select * from learn_upload_task where owner_subject = :owner and id in (:ids) "
                        + "order by created_at desc",
                new MapSqlParameterSource().addValue("owner", ownerSubject).addValue("ids", ids),
                (rs, rowNum) -> taskRow(rs));
    }

    /** 按做题时间（exam_date，缺失回退创建时间）筛选任务（ADR-0100）。 */
    public List<TaskRow> findTasksByExamDateBetween(String ownerSubject, UUID childId,
                                                    java.time.LocalDate fromDate,
                                                    java.time.LocalDate toDate,
                                                    Instant fromInclusive, Instant toExclusive) {
        return jdbc.query(
                "select * from learn_upload_task "
                        + "where owner_subject = :owner and child_id = :childId "
                        + "  and ("
                        + "    (exam_date is not null and exam_date >= :fromDate and exam_date <= :toDate) "
                        + "    or (exam_date is null and created_at >= :from and created_at < :to)"
                        + "  ) "
                        + "order by coalesce(exam_date, cast(created_at as date)) desc, created_at desc",
                new MapSqlParameterSource()
                        .addValue("owner", ownerSubject)
                        .addValue("childId", childId)
                        .addValue("fromDate", java.sql.Date.valueOf(fromDate))
                        .addValue("toDate", java.sql.Date.valueOf(toDate))
                        .addValue("from", Timestamp.from(fromInclusive))
                        .addValue("to", Timestamp.from(toExclusive)),
                (rs, rowNum) -> taskRow(rs));
    }

    public void updateState(UUID id, String status, int progress, String errorMessage, Instant now) {
        jdbc.update(
                "update learn_upload_task set status = :status, progress = :progress, "
                        + "error_message = :error, updated_at = :now where id = :id",
                new MapSqlParameterSource()
                        .addValue("id", id)
                        .addValue("status", status)
                        .addValue("progress", progress)
                        .addValue("error", errorMessage == null ? "" : truncate(errorMessage, 500))
                        .addValue("now", Timestamp.from(now)));
    }

    public boolean updateNote(UUID id, String ownerSubject, String note, Instant now) {
        return jdbc.update(
                "update learn_upload_task set note = :note, updated_at = :now "
                        + "where id = :id and owner_subject = :owner",
                new MapSqlParameterSource()
                        .addValue("id", id)
                        .addValue("owner", ownerSubject)
                        .addValue("note", note == null ? "" : truncate(note, 2000))
                        .addValue("now", Timestamp.from(now))) > 0;
    }

    public boolean updateRecognizePrompt(UUID id, String ownerSubject, String prompt, Instant now) {
        return jdbc.update(
                "update learn_upload_task set recognize_prompt_extra = :prompt, updated_at = :now "
                        + "where id = :id and owner_subject = :owner",
                new MapSqlParameterSource()
                        .addValue("id", id)
                        .addValue("owner", ownerSubject)
                        .addValue("prompt", prompt == null ? "" : truncate(prompt, 1000))
                        .addValue("now", Timestamp.from(now))) > 0;
    }

    /** 识别开始时记录实际使用的提示词快照（ADR-0119）。 */
    public void updateRecognizePromptUsed(UUID id, String prompt, Instant now) {
        jdbc.update(
                "update learn_upload_task set recognize_prompt_used = :prompt, updated_at = :now "
                        + "where id = :id",
                new MapSqlParameterSource()
                        .addValue("id", id)
                        .addValue("prompt", prompt == null ? "" : truncate(prompt, 1000))
                        .addValue("now", Timestamp.from(now)));
    }

    public Optional<String> findRecognizePromptExtra(UUID id) {
        return jdbc.query(
                "select recognize_prompt_extra from learn_upload_task where id = :id",
                new MapSqlParameterSource("id", id),
                (rs, rowNum) -> rs.getString("recognize_prompt_extra")).stream().findFirst();
    }

    public boolean updateTitle(UUID id, String ownerSubject, String title, Instant now) {
        return jdbc.update(
                "update learn_upload_task set title = :title, updated_at = :now "
                        + "where id = :id and owner_subject = :owner",
                new MapSqlParameterSource()
                        .addValue("id", id)
                        .addValue("owner", ownerSubject)
                        .addValue("title", title)
                        .addValue("now", Timestamp.from(now))) > 0;
    }

    public void incrementAnalysisCount(UUID id, Instant now) {
        jdbc.update(
                "update learn_upload_task set analysis_count = analysis_count + 1, updated_at = :now "
                        + "where id = :id",
                new MapSqlParameterSource().addValue("id", id).addValue("now", Timestamp.from(now)));
    }

    /** 识别失败时归还本次尝试占用的任务识别次数（ADR-0060），失败不应消耗配额。 */
    public void decrementAnalysisCount(UUID id, Instant now) {
        jdbc.update(
                "update learn_upload_task set analysis_count = greatest(0, analysis_count - 1), "
                        + "updated_at = :now where id = :id",
                new MapSqlParameterSource().addValue("id", id).addValue("now", Timestamp.from(now)));
    }

    public void markAllImagesAnalyzed(UUID taskId, Instant now) {
        jdbc.update(
                "update learn_task_image set analyzed_at = :now "
                        + "where task_id = :taskId and analyzed_at is null",
                new MapSqlParameterSource().addValue("taskId", taskId).addValue("now", Timestamp.from(now)));
    }

    public void markImageAnalyzed(UUID imageId, Instant now) {
        jdbc.update(
                "update learn_task_image set analyzed_at = :now where id = :imageId and analyzed_at is null",
                new MapSqlParameterSource().addValue("imageId", imageId).addValue("now", Timestamp.from(now)));
    }

    public void incrementImageCount(UUID id, int delta, Instant now) {
        jdbc.update(
                "update learn_upload_task set image_count = greatest(0, image_count + :delta), "
                        + "updated_at = :now where id = :id",
                new MapSqlParameterSource()
                        .addValue("id", id)
                        .addValue("delta", delta)
                        .addValue("now", Timestamp.from(now)));
    }

    /** 服务重启后把卡在 ANALYZING 的任务标为 FAILED，避免前端无限轮询。 */
    public int failStaleAnalyzing(Instant cutoff) {
        return jdbc.update(
                "update learn_upload_task set status = 'FAILED', progress = 0, "
                        + "error_message = 'analysis interrupted by restart', updated_at = now() "
                        + "where status = 'ANALYZING' and updated_at < :cutoff",
                new MapSqlParameterSource("cutoff", Timestamp.from(cutoff)));
    }

    public boolean deleteTask(UUID id, String ownerSubject) {
        return jdbc.update(
                "delete from learn_upload_task where id = :id and owner_subject = :owner",
                new MapSqlParameterSource().addValue("id", id).addValue("owner", ownerSubject)) > 0;
    }

    public List<LearnTaskSummaryView> findPage(String ownerSubject, UUID childId,
                                               int limit, int offset) {
        return jdbc.query(
                "select t.id, t.child_id, t.grade_id, t.title, t.status, t.progress, t.image_count, "
                        + "  t.exam_date, t.deprecated, t.created_at, "
                        + "  coalesce(g.grade, (select gg.grade from learn_child_grade gg "
                        + "    where gg.child_id = t.child_id and gg.effective order by gg.created_at limit 1), '') "
                        + "    as grade_name, "
                        + "  coalesce(g.subject, (select gg.subject from learn_child_grade gg "
                        + "    where gg.child_id = t.child_id and gg.effective order by gg.created_at limit 1), '') "
                        + "    as subject_name, "
                        + "  (select count(*) from learn_annotation a where a.task_id = t.id) as annotations, "
                        + "  (select count(*) from learn_annotation a where a.task_id = t.id "
                        + "    and a.status = 'WRONG' and a.merged_into is null) as wrong_count, "
                        + "  exists(select 1 from learn_summary s where s.task_id = t.id) as has_summary "
                        + "from learn_upload_task t "
                        + "left join learn_child_grade g on g.id = t.grade_id "
                        + "where t.owner_subject = :owner "
                        // 必须 cast：JDBC 发送的是无类型参数，Postgres 无法推断 `? is null` 的类型
                        + "  and (cast(:childId as uuid) is null or t.child_id = cast(:childId as uuid)) "
                        + "order by t.deprecated asc, t.created_at desc, t.id desc limit :limit offset :offset",
                new MapSqlParameterSource()
                        .addValue("owner", ownerSubject)
                        .addValue("childId", childId)
                        .addValue("limit", limit)
                        .addValue("offset", offset),
                (rs, rowNum) -> new LearnTaskSummaryView(
                        rs.getObject("id", UUID.class),
                        rs.getObject("child_id", UUID.class),
                        rs.getObject("grade_id", UUID.class),
                        rs.getString("grade_name"),
                        rs.getString("subject_name"),
                        rs.getString("title"),
                        rs.getString("status"),
                        rs.getInt("progress"),
                        rs.getInt("image_count"),
                        rs.getInt("annotations"),
                        rs.getInt("wrong_count"),
                        rs.getObject("exam_date", LocalDate.class),
                        rs.getBoolean("deprecated"),
                        rs.getBoolean("has_summary"),
                        rs.getTimestamp("created_at").toInstant()));
    }

    public long countPage(String ownerSubject, UUID childId) {
        Long total = jdbc.queryForObject(
                "select count(*) from learn_upload_task t where t.owner_subject = :owner "
                        + "and (cast(:childId as uuid) is null or t.child_id = cast(:childId as uuid))",
                new MapSqlParameterSource().addValue("owner", ownerSubject).addValue("childId", childId),
                Long.class);
        return total == null ? 0L : total;
    }

    public void insertImage(UUID id, UUID taskId, int ordinal, String fileName,
                            String contentType, long byteSize, String storagePath, Instant now) {
        jdbc.update(
                "insert into learn_task_image "
                        + "(id, task_id, ordinal, file_name, content_type, byte_size, storage_path, created_at) "
                        + "values (:id, :taskId, :ordinal, :fileName, :contentType, :byteSize, :storagePath, :now)",
                new MapSqlParameterSource()
                        .addValue("id", id)
                        .addValue("taskId", taskId)
                        .addValue("ordinal", ordinal)
                        .addValue("fileName", fileName)
                        .addValue("contentType", contentType)
                        .addValue("byteSize", byteSize)
                        .addValue("storagePath", storagePath)
                        .addValue("now", Timestamp.from(now)));
    }

    public List<ImageRow> findImages(UUID taskId) {
        return jdbc.query(
                "select id, task_id, ordinal, file_name, content_type, byte_size, storage_path, analyzed_at "
                        + "from learn_task_image where task_id = :taskId order by ordinal",
                new MapSqlParameterSource("taskId", taskId),
                (rs, rowNum) -> imageRow(rs));
    }

    public boolean updateImageOrdinal(UUID taskId, UUID imageId, int ordinal) {
        return jdbc.update(
                "update learn_task_image set ordinal = :ordinal "
                        + "where task_id = :taskId and id = :imageId",
                new MapSqlParameterSource()
                        .addValue("taskId", taskId)
                        .addValue("imageId", imageId)
                        .addValue("ordinal", ordinal)) > 0;
    }

    public Optional<ImageRow> findImage(UUID taskId, UUID imageId) {
        return jdbc.query(
                "select id, task_id, ordinal, file_name, content_type, byte_size, storage_path, analyzed_at "
                        + "from learn_task_image where task_id = :taskId and id = :imageId",
                new MapSqlParameterSource().addValue("taskId", taskId).addValue("imageId", imageId),
                (rs, rowNum) -> imageRow(rs)).stream().findFirst();
    }

    public boolean deleteImage(UUID taskId, UUID imageId) {
        return jdbc.update(
                "delete from learn_task_image where task_id = :taskId and id = :imageId",
                new MapSqlParameterSource().addValue("taskId", taskId).addValue("imageId", imageId)) > 0;
    }

    /** 重新识别前清理上一轮模型标注；手工标注（source=MANUAL）保留（ADR-0049 §1）。 */
    public int deleteModelAnnotations(UUID taskId) {
        return jdbc.update(
                "delete from learn_annotation where task_id = :taskId and source = 'MODEL'",
                new MapSqlParameterSource("taskId", taskId));
    }

    /** 单图重新识别只清理该图的模型标注，避免影响同任务其他图片（ADR-0054 #76）。 */
    public int deleteModelAnnotations(UUID taskId, UUID imageId) {
        return jdbc.update(
                "delete from learn_annotation where task_id = :taskId and image_id = :imageId "
                        + "and source = 'MODEL'",
                new MapSqlParameterSource()
                        .addValue("taskId", taskId)
                        .addValue("imageId", imageId));
    }

    public void saveImageDiagnostics(UUID imageId, String rawText, int markerCount, int ocrBlockCount,
                                     int droppedCount, int ocrGroupCount, int candidateCount,
                                     int redClusterCount, String ocrBlocksJson,
                                     String redClustersJson, String pipelineNote) {
        jdbc.update(
                "update learn_task_image set ocr_raw_text = :rawText, ocr_marker_count = :markerCount, "
                        + "  ocr_block_count = :blockCount, ocr_dropped_count = :droppedCount, "
                        + "  ocr_group_count = :groupCount, candidate_count = :candidateCount, "
                        + "  red_cluster_count = :redClusterCount, ocr_blocks_json = :blocksJson, "
                        + "  red_clusters_json = :clustersJson, pipeline_note = :note "
                        + "where id = :imageId",
                new MapSqlParameterSource()
                        .addValue("imageId", imageId)
                        .addValue("rawText", rawText == null ? "" : rawText)
                        .addValue("markerCount", markerCount)
                        .addValue("blockCount", ocrBlockCount)
                        .addValue("droppedCount", droppedCount)
                        .addValue("groupCount", ocrGroupCount)
                        .addValue("candidateCount", candidateCount)
                        .addValue("redClusterCount", redClusterCount)
                        .addValue("blocksJson", ocrBlocksJson == null ? "[]" : ocrBlocksJson)
                        .addValue("clustersJson", redClustersJson == null ? "[]" : redClustersJson)
                        .addValue("note", pipelineNote == null ? "" : truncate(pipelineNote, 500)));
    }

    public Optional<ImageDiagnosticsRow> findImageDiagnostics(UUID taskId, UUID imageId) {
        return jdbc.query(
                "select id, ordinal, file_name, ocr_raw_text, ocr_marker_count, ocr_block_count, "
                        + "  ocr_dropped_count, ocr_group_count, candidate_count, red_cluster_count, "
                        + "  ocr_blocks_json, red_clusters_json, pipeline_note "
                        + "from learn_task_image where task_id = :taskId and id = :imageId",
                new MapSqlParameterSource().addValue("taskId", taskId).addValue("imageId", imageId),
                (rs, rowNum) -> new ImageDiagnosticsRow(
                        rs.getObject("id", UUID.class),
                        rs.getInt("ordinal"),
                        rs.getString("file_name"),
                        rs.getString("ocr_raw_text"),
                        rs.getInt("ocr_marker_count"),
                        rs.getInt("ocr_block_count"),
                        rs.getInt("ocr_dropped_count"),
                        rs.getInt("ocr_group_count"),
                        rs.getInt("candidate_count"),
                        rs.getInt("red_cluster_count"),
                        rs.getString("ocr_blocks_json"),
                        rs.getString("red_clusters_json"),
                        rs.getString("pipeline_note"))).stream().findFirst();
    }

    public DiagnosticsSummary summarizeDiagnostics(UUID taskId) {
        DiagnosticsSummary summary = jdbc.queryForObject(
                "select coalesce(sum(ocr_marker_count), 0) as markers, "
                        + "  coalesce(sum(ocr_block_count), 0) as blocks, "
                        + "  coalesce(sum(ocr_dropped_count), 0) as dropped, "
                        + "  coalesce(sum(ocr_group_count), 0) as groups, "
                        + "  coalesce(sum(candidate_count), 0) as candidates, "
                        + "  coalesce(sum(red_cluster_count), 0) as clusters "
                        + "from learn_task_image where task_id = :taskId",
                new MapSqlParameterSource("taskId", taskId),
                (rs, rowNum) -> new DiagnosticsSummary(
                        rs.getInt("markers"),
                        rs.getInt("blocks"),
                        rs.getInt("dropped"),
                        rs.getInt("groups"),
                        rs.getInt("candidates"),
                        rs.getInt("clusters")));
        return summary == null ? DiagnosticsSummary.EMPTY : summary;
    }

    public void insertAnnotation(UUID id, UUID taskId, UUID imageId, double x, double y,
                                 double w, double h, String label, String errorType,
                                 String questionType, String status, String stem,
                                 String questionText,
                                 UUID chapterId, UUID knowledgePointId, double confidence,
                                 String source, String autoStatus, Instant now) {
        String storedQuestion = questionText == null || questionText.isBlank()
                ? (stem == null ? "" : truncate(stem, 4000)) : truncate(questionText, 4000);
        jdbc.update(
                "insert into learn_annotation "
                        + "(id, task_id, image_id, x, y, w, h, label, error_type, question_type, status, "
                        + " stem, question_text, chapter_id, knowledge_point_id, confidence, source, auto_status, created_at, updated_at) "
                        + "values (:id, :taskId, :imageId, :x, :y, :w, :h, :label, :errorType, "
                        + " :questionType, :status, :stem, :questionText, :chapterId, :knowledgePointId, :confidence, "
                        + " :source, :autoStatus, :now, :now)",
                new MapSqlParameterSource()
                        .addValue("id", id)
                        .addValue("taskId", taskId)
                        .addValue("imageId", imageId)
                        .addValue("x", BigDecimal.valueOf(x))
                        .addValue("y", BigDecimal.valueOf(y))
                        .addValue("w", BigDecimal.valueOf(w))
                        .addValue("h", BigDecimal.valueOf(h))
                        .addValue("label", label)
                        .addValue("errorType", errorType == null ? "" : errorType)
                        .addValue("questionType", questionType == null ? "未分类" : questionType)
                        .addValue("status", status == null ? "WRONG" : status)
                        .addValue("stem", stem == null ? "" : stem)
                        .addValue("questionText", storedQuestion)
                        .addValue("chapterId", chapterId)
                        .addValue("knowledgePointId", knowledgePointId)
                        .addValue("confidence", BigDecimal.valueOf(confidence))
                        .addValue("source", source)
                        .addValue("autoStatus", autoStatus)
                        .addValue("now", Timestamp.from(now)));
    }

    public boolean updateAnnotation(UUID taskId, UUID annotationId, double x, double y,
                                    double w, double h, String label, String errorType,
                                    String questionType, String status, String stem,
                                    UUID chapterId, UUID knowledgePointId, Instant now) {
        return jdbc.update(
                "update learn_annotation set x = :x, y = :y, w = :w, h = :h, label = :label, "
                        + "error_type = :errorType, question_type = :questionType, status = :status, "
                        + "stem = :stem, chapter_id = :chapterId, knowledge_point_id = :knowledgePointId, "
                        + "source = 'MANUAL', "
                        + "box_edited = box_edited or x <> :x or y <> :y or w <> :w or h <> :h, "
                        + "updated_at = :now "
                        + "where task_id = :taskId and id = :id",
                new MapSqlParameterSource()
                        .addValue("taskId", taskId)
                        .addValue("id", annotationId)
                        .addValue("x", BigDecimal.valueOf(x))
                        .addValue("y", BigDecimal.valueOf(y))
                        .addValue("w", BigDecimal.valueOf(w))
                        .addValue("h", BigDecimal.valueOf(h))
                        .addValue("label", label)
                        .addValue("errorType", errorType == null ? "" : errorType)
                        .addValue("questionType", questionType == null ? "未分类" : questionType)
                        .addValue("status", status == null ? "WRONG" : status)
                        .addValue("stem", stem == null ? "" : stem)
                        .addValue("chapterId", chapterId)
                        .addValue("knowledgePointId", knowledgePointId)
                        .addValue("now", Timestamp.from(now))) > 0;
    }

    /** 回写错题的章节/知识点关联（ADR-0058 #95）。 */
    public boolean updateAnnotationAssociation(UUID taskId, UUID annotationId, UUID chapterId,
                                               UUID knowledgePointId, Instant now) {
        return jdbc.update(
                "update learn_annotation set chapter_id = :chapterId, knowledge_point_id = :knowledgePointId, "
                        + "  updated_at = :now "
                        + "where task_id = :taskId and id = :id",
                new MapSqlParameterSource()
                        .addValue("taskId", taskId)
                        .addValue("id", annotationId)
                        .addValue("chapterId", chapterId)
                        .addValue("knowledgePointId", knowledgePointId)
                        .addValue("now", Timestamp.from(now))) > 0;
    }

    public boolean deleteAnnotation(UUID taskId, UUID annotationId) {
        return jdbc.update(
                "delete from learn_annotation where task_id = :taskId and id = :id",
                new MapSqlParameterSource().addValue("taskId", taskId).addValue("id", annotationId)) > 0;
    }

    /** 删除标记框：题目仍保留在数据库中并标记为正确（保留 auto_status 以便统计 FP，ADR-0073 #128）。 */
    public boolean markAnnotationCorrect(UUID taskId, UUID annotationId, Instant now) {
        return jdbc.update(
                "update learn_annotation set status = 'CORRECT', updated_at = :now "
                        + "where task_id = :taskId and id = :id",
                new MapSqlParameterSource()
                        .addValue("taskId", taskId)
                        .addValue("id", annotationId)
                        .addValue("now", Timestamp.from(now))) > 0;
    }

    /** 保存题目修改版本（多次编辑覆盖同一修改版本）并切换当前生效版本（ADR-0074 #142）。 */
    public boolean updateAnnotationQuestion(UUID taskId, UUID annotationId, String editedText,
                                            String activeVersion, Instant now) {
        return jdbc.update(
                "update learn_annotation set edited_question_text = :editedText, "
                        + "  active_version = :activeVersion, updated_at = :now "
                        + "where task_id = :taskId and id = :id",
                new MapSqlParameterSource()
                        .addValue("taskId", taskId)
                        .addValue("id", annotationId)
                        .addValue("editedText", editedText == null ? "" : editedText)
                        .addValue("activeVersion", activeVersion)
                        .addValue("now", Timestamp.from(now))) > 0;
    }

    /** 重新识别框文字写入修改版本并清除手动改框标记（ADR-0078 #149）。 */
    public boolean updateAnnotationRecognizedText(UUID taskId, UUID annotationId, String text, Instant now) {
        return jdbc.update(
                "update learn_annotation set edited_question_text = :text, active_version = 'EDITED', "
                        + "  box_edited = false, updated_at = :now "
                        + "where task_id = :taskId and id = :id",
                new MapSqlParameterSource()
                        .addValue("taskId", taskId)
                        .addValue("id", annotationId)
                        .addValue("text", text == null ? "" : text)
                        .addValue("now", Timestamp.from(now))) > 0;
    }

    /** 把被合并的源题目挂到主题目下，源记录保留不删除（ADR-0074 #142）。 */
    public int markAnnotationsMerged(UUID taskId, Collection<UUID> annotationIds,
                                     UUID targetId, Instant now) {
        if (annotationIds == null || annotationIds.isEmpty()) {
            return 0;
        }
        return jdbc.update(
                "update learn_annotation set merged_into = :targetId, updated_at = :now "
                        + "where task_id = :taskId and id in (:ids) and id <> :targetId",
                new MapSqlParameterSource()
                        .addValue("taskId", taskId)
                        .addValue("ids", annotationIds)
                        .addValue("targetId", targetId)
                        .addValue("now", Timestamp.from(now)));
    }

    /** 题集拖拽排序：按给定顺序写 sort_order（ADR-0074 #142）。 */
    public int updateAnnotationOrder(UUID taskId, List<UUID> annotationIds, Instant now) {
        if (annotationIds == null || annotationIds.isEmpty()) {
            return 0;
        }
        int updated = 0;
        for (int i = 0; i < annotationIds.size(); i++) {
            updated += jdbc.update(
                    "update learn_annotation set sort_order = :sortOrder, updated_at = :now "
                            + "where task_id = :taskId and id = :id",
                    new MapSqlParameterSource()
                            .addValue("taskId", taskId)
                            .addValue("id", annotationIds.get(i))
                            .addValue("sortOrder", i + 1)
                            .addValue("now", Timestamp.from(now)));
        }
        return updated;
    }

    /** 修改任务基础信息（标题/年级/单元/做题日期，ADR-0057 #93）。 */
    public boolean updateTaskMeta(UUID id, UUID gradeId, Integer unitNo, String unitLabel,
                                  LocalDate examDate, String title, Instant now) {
        return jdbc.update(
                "update learn_upload_task set title = :title, grade_id = :gradeId, unit_no = :unitNo, "
                        + "  unit_label = :unitLabel, exam_date = :examDate, updated_at = :now "
                        + "where id = :id",
                new MapSqlParameterSource()
                        .addValue("id", id)
                        .addValue("gradeId", gradeId)
                        .addValue("unitNo", unitNo)
                        .addValue("unitLabel", unitLabel == null ? "" : unitLabel)
                        .addValue("examDate", java.sql.Date.valueOf(examDate))
                        .addValue("title", title)
                        .addValue("now", Timestamp.from(now))) > 0;
    }

    /** 废弃/恢复任务（ADR-0061 #104）：只改标记，不删除数据。 */
    public boolean setDeprecated(UUID id, String ownerSubject, boolean deprecated, Instant now) {
        return jdbc.update(
                "update learn_upload_task set deprecated = :deprecated, updated_at = :now "
                        + "where id = :id and owner_subject = :owner",
                new MapSqlParameterSource()
                        .addValue("id", id)
                        .addValue("owner", ownerSubject)
                        .addValue("deprecated", deprecated)
                        .addValue("now", Timestamp.from(now))) > 0;
    }

    public List<LearnAnnotationView> findAnnotations(UUID taskId) {
        return jdbc.query(
                "select a.id, a.image_id, a.x, a.y, a.w, a.h, a.label, a.error_type, "
                        + "  a.question_type, a.status, a.stem, a.question_text, a.chapter_id, c.path as chapter_path, "
                        + "  a.knowledge_point_id, k.name as kp_name, a.confidence, a.source, a.auto_status, "
                        + "  a.edited_question_text, a.active_version, a.merged_into, a.sort_order, "
                        + "  a.box_edited "
                        + "from learn_annotation a "
                        + "left join learn_textbook_chapter c on c.id = a.chapter_id "
                        + "left join learn_knowledge_point k on k.id = a.knowledge_point_id "
                        + "where a.task_id = :taskId "
                        + "order by a.sort_order nulls last, a.created_at, a.id",
                new MapSqlParameterSource("taskId", taskId),
                (rs, rowNum) -> annotationView(rs));
    }

    private static TaskRow taskRow(ResultSet rs) throws SQLException {
        return new TaskRow(
                rs.getObject("id", UUID.class),
                rs.getString("owner_subject"),
                rs.getObject("child_id", UUID.class),
                rs.getObject("grade_id", UUID.class),
                (Integer) rs.getObject("unit_no"),
                rs.getString("unit_label"),
                rs.getObject("exam_date", LocalDate.class),
                rs.getString("title"),
                rs.getString("status"),
                rs.getInt("progress"),
                rs.getInt("image_count"),
                rs.getInt("analysis_count"),
                rs.getBoolean("deprecated"),
                rs.getString("error_message"),
                rs.getString("note"),
                rs.getString("recognize_prompt_extra"),
                rs.getString("recognize_prompt_used"),
                rs.getTimestamp("created_at").toInstant(),
                rs.getTimestamp("updated_at").toInstant());
    }

    private static ImageRow imageRow(ResultSet rs) throws SQLException {
        return new ImageRow(
                rs.getObject("id", UUID.class),
                rs.getObject("task_id", UUID.class),
                rs.getInt("ordinal"),
                rs.getString("file_name"),
                rs.getString("content_type"),
                rs.getLong("byte_size"),
                rs.getString("storage_path"),
                rs.getTimestamp("analyzed_at") == null ? null : rs.getTimestamp("analyzed_at").toInstant());
    }

    private static LearnAnnotationView annotationView(ResultSet rs) throws SQLException {
        return new LearnAnnotationView(
                rs.getObject("id", UUID.class),
                rs.getObject("image_id", UUID.class),
                rs.getBigDecimal("x").doubleValue(),
                rs.getBigDecimal("y").doubleValue(),
                rs.getBigDecimal("w").doubleValue(),
                rs.getBigDecimal("h").doubleValue(),
                rs.getString("label"),
                rs.getString("error_type"),
                rs.getString("question_type"),
                rs.getString("status"),
                rs.getString("stem"),
                rs.getObject("chapter_id", UUID.class),
                rs.getString("chapter_path"),
                rs.getObject("knowledge_point_id", UUID.class),
                rs.getString("kp_name"),
                rs.getBigDecimal("confidence").doubleValue(),
                rs.getString("source"),
                rs.getString("auto_status"),
                rs.getString("question_text"),
                rs.getString("edited_question_text") == null ? "" : rs.getString("edited_question_text"),
                rs.getString("active_version") == null ? "ORIGINAL" : rs.getString("active_version"),
                rs.getObject("merged_into", UUID.class),
                (Integer) rs.getObject("sort_order"),
                rs.getBoolean("box_edited"));
    }

    static String truncate(String value, int max) {
        return value.length() <= max ? value : value.substring(0, max);
    }
}
