package com.triagedeck.learn.repo;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import com.triagedeck.learn.api.LearnAnnotationView;
import com.triagedeck.learn.api.LearnTaskSummaryView;

import static org.assertj.core.api.Assertions.assertThat;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.testcontainers.DockerClientFactory;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;

/**
 * learn 查询在真 Postgres 上的回归测试。
 *
 * <p>背景（ADR-0038）：JDBC 发送的是无类型参数，`(:childId is null or ...)` 会让
 * Postgres 报 `could not determine data type of parameter $2`（线上 500）。这里用
 * Testcontainers + 仓库里的 Flyway 迁移跑真实 SQL，覆盖「不传 childId / 传 childId」两条路径。</p>
 */
class LearnSqlIT {

    private static final String OWNER = "subject-owner";

    private static PostgreSQLContainer<?> postgres;
    private static LearnTaskRepository taskRepository;
    private static LearnSummaryRepository summaryRepository;
    private static LearnTextbookJobRepository jobRepository;
    private static NamedParameterJdbcTemplate jdbc;

    private static UUID childA;
    private static UUID childB;

    @BeforeAll
    static void migrate() {
        Assumptions.assumeTrue(DockerClientFactory.instance().isDockerAvailable(),
                "docker is required for LearnSqlIT");
        postgres = new PostgreSQLContainer<>(DockerImageName.parse("postgres:16"));
        postgres.start();
        DriverManagerDataSource dataSource = new DriverManagerDataSource(
                postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword());
        // 迁移脚本以 test 资源根挂载（learn/build.gradle.kts），因此位置是 classpath 根
        Flyway.configure().dataSource(dataSource).locations("classpath:").load().migrate();

        jdbc = new NamedParameterJdbcTemplate(dataSource);
        taskRepository = new LearnTaskRepository(jdbc);
        summaryRepository = new LearnSummaryRepository(jdbc);
        jobRepository = new LearnTextbookJobRepository(jdbc);

        childA = insertChild(jdbc, "小明");
        childB = insertChild(jdbc, "小红");
        taskRepository.insertTask(UUID.randomUUID(), OWNER, childA, null, null, "", LocalDate.now(), "第一单元测验", Instant.now());
        taskRepository.insertTask(UUID.randomUUID(), OWNER, childB, null, null, "", LocalDate.now(), "第二单元测验", Instant.now());
        insertStageReport(jdbc, childA);
        insertStageReport(jdbc, childB);
    }

    @Test
    void should_list_all_tasks_when_child_id_is_null() {
        assertThat(taskRepository.findPage(OWNER, null, 20, 0)).hasSize(2);
        assertThat(taskRepository.countPage(OWNER, null)).isEqualTo(2);
    }

    @Test
    void should_filter_tasks_by_child_id() {
        var items = taskRepository.findPage(OWNER, childA, 20, 0);

        assertThat(items).hasSize(1);
        assertThat(items.get(0)).extracting(LearnTaskSummaryView::childId).isEqualTo(childA);
        assertThat(taskRepository.countPage(OWNER, childA)).isEqualTo(1);
    }

    @Test
    void should_list_stage_reports_when_child_id_is_null() {
        assertThat(summaryRepository.findStageReports(OWNER, null, 20, 0)).hasSize(2);
        assertThat(summaryRepository.countStageReports(OWNER, null)).isEqualTo(2);
    }

    @Test
    void should_filter_stage_reports_by_child_id() {
        assertThat(summaryRepository.findStageReports(OWNER, childB, 20, 0)).hasSize(1);
        assertThat(summaryRepository.countStageReports(OWNER, childB)).isEqualTo(1);
    }

    @Test
    void should_store_unit_label_and_read_back() {
        UUID taskId = UUID.randomUUID();
        taskRepository.insertTask(taskId, OWNER, childA, null, null, "期中", LocalDate.now(), "期中练习", Instant.now());

        LearnTaskRepository.TaskRow row = taskRepository.findTask(taskId, OWNER).orElseThrow();
        assertThat(row.unitNo()).isNull();
        assertThat(row.unitLabel()).isEqualTo("期中");
    }

    @Test
    void should_delete_only_model_annotations() {
        UUID taskId = UUID.randomUUID();
        UUID imageId = UUID.randomUUID();
        taskRepository.insertTask(taskId, "subject-annotation", childA, null, null, "", LocalDate.now(), "标注任务", Instant.now());
        taskRepository.insertImage(imageId, taskId, 1, "page.jpg", "image/jpeg", 100,
                "annotation/page.jpg", Instant.now());
        taskRepository.insertAnnotation(UUID.randomUUID(), taskId, imageId, 0.1, 0.1, 0.2, 0.2,
                "旧模型", "计算错误", "计算", "WRONG", "", "题1. 3.5×4=? A. 1 B. 2", null, null, 0.8, "MODEL", "WRONG", Instant.now());
        taskRepository.insertAnnotation(UUID.randomUUID(), taskId, imageId, 0.1, 0.5, 0.2, 0.2,
                "手工", "概念错误", "未分类", "WRONG", "", "", null, null, 1.0, "MANUAL", null, Instant.now());

        assertThat(taskRepository.deleteModelAnnotations(taskId)).isEqualTo(1);
        assertThat(taskRepository.findAnnotations(taskId))
                .extracting(LearnAnnotationView::source).containsExactly("MANUAL");
    }

    @Test
    void should_delete_only_model_annotations_of_one_image() {
        UUID taskId = UUID.randomUUID();
        UUID imageA = UUID.randomUUID();
        UUID imageB = UUID.randomUUID();
        String owner = "subject-single-image";
        taskRepository.insertTask(taskId, owner, childA, null, null, "", LocalDate.now(), "单图任务", Instant.now());
        taskRepository.insertImage(imageA, taskId, 1, "a.jpg", "image/jpeg", 100, "single/a.jpg", Instant.now());
        taskRepository.insertImage(imageB, taskId, 2, "b.jpg", "image/jpeg", 100, "single/b.jpg", Instant.now());
        taskRepository.insertAnnotation(UUID.randomUUID(), taskId, imageA, 0.1, 0.1, 0.2, 0.2,
                "A模型", "计算错误", "计算", "CORRECT", "", "", null, null, 0.8, "MODEL", "WRONG", Instant.now());
        taskRepository.insertAnnotation(UUID.randomUUID(), taskId, imageB, 0.1, 0.1, 0.2, 0.2,
                "B模型", "计算错误", "计算", "CORRECT", "", "", null, null, 0.8, "MODEL", "WRONG", Instant.now());
        taskRepository.insertAnnotation(UUID.randomUUID(), taskId, imageA, 0.1, 0.5, 0.2, 0.2,
                "A手工", "概念错误", "未分类", "WRONG", "", "", null, null, 1.0, "MANUAL", null, Instant.now());

        assertThat(taskRepository.deleteModelAnnotations(taskId, imageA)).isEqualTo(1);
        assertThat(taskRepository.findAnnotations(taskId))
                .extracting(LearnAnnotationView::label)
                .containsExactlyInAnyOrder("B模型", "A手工");
    }

    @Test
    void should_store_and_read_question_text() {
        UUID taskId = UUID.randomUUID();
        UUID imageId = UUID.randomUUID();
        String owner = "subject-question-text";
        taskRepository.insertTask(taskId, owner, childA, null, null, "", LocalDate.now(), "完整题目", Instant.now());
        taskRepository.insertImage(imageId, taskId, 1, "q.jpg", "image/jpeg", 100, "q/q.jpg", Instant.now());
        taskRepository.insertAnnotation(UUID.randomUUID(), taskId, imageId, 0.1, 0.1, 0.5, 0.2,
                "第1题", "计算错误", "选择", "WRONG", "3.5×4=?",
                "1. 3.5×4=?\nA. 10  B. 14  C. 1.4", null, null, 0.8, "MODEL", "WRONG", Instant.now());

        LearnAnnotationView saved = taskRepository.findAnnotations(taskId).get(0);
        assertThat(saved.questionText()).contains("A. 10").contains("B. 14");
    }

    @Test
    void should_store_question_versions_merge_and_sort_order() {
        UUID taskId = UUID.randomUUID();
        UUID imageId = UUID.randomUUID();
        UUID first = UUID.randomUUID();
        UUID second = UUID.randomUUID();
        String owner = "subject-question-versions";
        taskRepository.insertTask(taskId, owner, childA, null, null, "", LocalDate.now(), "题目版本", Instant.now());
        taskRepository.insertImage(imageId, taskId, 1, "v.jpg", "image/jpeg", 100, "versions/v.jpg", Instant.now());
        Instant now = Instant.now();
        taskRepository.insertAnnotation(first, taskId, imageId, 0.1, 0.1, 0.2, 0.2,
                "题目A", "计算错误", "选择", "WRONG", "1. 原始题A", "1. 原始题A",
                null, null, 0.8, "MODEL", "WRONG", now);
        taskRepository.insertAnnotation(second, taskId, imageId, 0.1, 0.4, 0.2, 0.2,
                "题目B", "计算错误", "选择", "WRONG", "2. 原始题B", "2. 原始题B",
                null, null, 0.8, "MODEL", "WRONG", now);

        assertThat(taskRepository.updateAnnotationQuestion(taskId, first, "1. 修改题A", "EDITED", now)).isTrue();
        assertThat(taskRepository.markAnnotationCorrect(taskId, second, now)).isTrue();
        assertThat(taskRepository.markAnnotationsMerged(taskId, List.of(second), first, now)).isEqualTo(1);
        assertThat(taskRepository.updateAnnotationOrder(taskId, List.of(second, first), now)).isEqualTo(2);

        LearnAnnotationView edited = taskRepository.findAnnotations(taskId).stream()
                .filter(item -> item.id().equals(first)).findFirst().orElseThrow();
        LearnAnnotationView merged = taskRepository.findAnnotations(taskId).stream()
                .filter(item -> item.id().equals(second)).findFirst().orElseThrow();
        assertThat(edited.questionText()).isEqualTo("1. 原始题A");
        assertThat(edited.editedQuestionText()).isEqualTo("1. 修改题A");
        assertThat(edited.activeVersion()).isEqualTo("EDITED");
        assertThat(edited.sortOrder()).isEqualTo(2);
        assertThat(merged.status()).isEqualTo("CORRECT");
        assertThat(merged.mergedInto()).isEqualTo(first);
        assertThat(merged.sortOrder()).isEqualTo(1);
    }

    @Test
    void should_mark_box_edited_then_clear_after_ocr_recognized_text() {
        UUID taskId = UUID.randomUUID();
        UUID imageId = UUID.randomUUID();
        UUID annotationId = UUID.randomUUID();
        String owner = "subject-box-edited";
        taskRepository.insertTask(taskId, owner, childA, null, null, "", LocalDate.now(), "改框", Instant.now());
        taskRepository.insertImage(imageId, taskId, 1, "box.jpg", "image/jpeg", 100, "box/box.jpg", Instant.now());
        Instant now = Instant.now();
        taskRepository.insertAnnotation(annotationId, taskId, imageId, 0.1, 0.1, 0.2, 0.2,
                "题目", "计算错误", "选择", "WRONG", "1. 题干", "1. 原始题干",
                null, null, 0.8, "MODEL", "WRONG", now);

        assertThat(taskRepository.findAnnotations(taskId).get(0).boxEdited()).isFalse();
        assertThat(taskRepository.updateAnnotation(taskId, annotationId, 0.1, 0.1, 0.15, 0.2,
                "题目", "计算错误", "选择", "WRONG", "1. 题干", null, null, now)).isTrue();
        assertThat(taskRepository.findAnnotations(taskId).get(0).boxEdited()).isTrue();

        assertThat(taskRepository.updateAnnotationRecognizedText(taskId, annotationId, "1. 新题干", now)).isTrue();
        LearnAnnotationView recognized = taskRepository.findAnnotations(taskId).get(0);
        assertThat(recognized.editedQuestionText()).isEqualTo("1. 新题干");
        assertThat(recognized.activeVersion()).isEqualTo("EDITED");
        assertThat(recognized.boxEdited()).isFalse();
        assertThat(recognized.questionText()).isEqualTo("1. 原始题干");
    }

    @Test
    void should_save_and_read_image_diagnostics() {
        UUID taskId = UUID.randomUUID();
        UUID imageId = UUID.randomUUID();
        String owner = "subject-diagnostics";
        taskRepository.insertTask(taskId, owner, childA, null, null, "", LocalDate.now(), "诊断任务", Instant.now());
        taskRepository.insertImage(imageId, taskId, 1, "p.jpg", "image/jpeg", 100, "diag/p.jpg", Instant.now());

        taskRepository.saveImageDiagnostics(imageId, "<ref>raw</ref>", 5, 4, 1, 3, 3, 2,
                "[{\"x\":0.1,\"y\":0.2,\"w\":0.3,\"h\":0.1,\"text\":\"题\"}]",
                "[{\"x\":0.1,\"y\":0.2,\"w\":0.1,\"h\":0.1,\"text\":\"\"}]",
                "truncated=1");

        LearnTaskRepository.ImageDiagnosticsRow row = taskRepository
                .findImageDiagnostics(taskId, imageId).orElseThrow();
        assertThat(row.markerCount()).isEqualTo(5);
        assertThat(row.ocrBlockCount()).isEqualTo(4);
        assertThat(row.droppedCount()).isEqualTo(1);
        assertThat(row.ocrGroupCount()).isEqualTo(3);
        assertThat(row.candidateCount()).isEqualTo(3);
        assertThat(row.redClusterCount()).isEqualTo(2);
        assertThat(row.rawText()).isEqualTo("<ref>raw</ref>");
        assertThat(row.pipelineNote()).isEqualTo("truncated=1");
        assertThat(row.ocrBlocksJson()).contains("题");
        var summary = taskRepository.summarizeDiagnostics(taskId);
        assertThat(summary.markerCount()).isEqualTo(5);
        assertThat(summary.ocrBlockCount()).isEqualTo(4);
        assertThat(summary.droppedCount()).isEqualTo(1);
    }

    @Test
    void should_store_textbook_job_progress_and_draft() {
        UUID jobId = UUID.randomUUID();
        jobRepository.insert(jobId, OWNER, "三年级数学.docx", "application/pdf", 1024,
                "textbook-jobs/" + jobId + "/source.docx", "", "", Instant.now());
        assertThat(jobRepository.find(jobId, OWNER)).get()
                .extracting(LearnTextbookJobRepository.JobRow::status).isEqualTo("PENDING");

        jobRepository.updateState(jobId, "PARSING", 40, "", Instant.now());
        jobRepository.updateReady(jobId, "{\"textbook\":{},\"chapters\":[]}", "[\"提示\"]", Instant.now());

        LearnTextbookJobRepository.JobRow ready = jobRepository.find(jobId, OWNER).orElseThrow();
        assertThat(ready.status()).isEqualTo("READY");
        assertThat(ready.progress()).isEqualTo(100);
        assertThat(ready.draftJson()).contains("chapters");
        assertThat(jobRepository.findRecent(OWNER, 5)).hasSize(1);
        assertThat(jobRepository.delete(jobId, "subject-other")).isFalse();
        assertThat(jobRepository.delete(jobId, OWNER)).isTrue();
        assertThat(jobRepository.find(jobId)).isEmpty();
    }


    @Test
    void should_recall_by_keywords_without_sql_error() {
        UUID textbookId = UUID.randomUUID();
        UUID chapterId = UUID.randomUUID();
        UUID kpId = UUID.randomUUID();
        jdbc.update("insert into learn_textbook (id, subject, grade, publisher, edition, title, source) "
                        + "values (:id, '语文', '七年级', '测试社', 'v1', '语文测试教材', 'BUILTIN')",
                new MapSqlParameterSource().addValue("id", textbookId));
        jdbc.update("insert into learn_textbook_chapter (id, textbook_id, ordinal, title, path) "
                        + "values (:id, :textbookId, 1, '病句辨析', '第三单元 / 病句辨析')",
                new MapSqlParameterSource().addValue("id", chapterId).addValue("textbookId", textbookId));
        jdbc.update("insert into learn_knowledge_point (id, chapter_id, code, name, description) "
                        + "values (:id, :chapterId, 'KP1', '病句辨析', '')",
                new MapSqlParameterSource().addValue("id", kpId).addValue("chapterId", chapterId));
        jdbc.update("insert into learn_textbook_chunk (id, textbook_id, chapter_id, knowledge_point_id, "
                        + "ordinal, content, char_count) values (:id, :textbookId, :chapterId, :kpId, 1, "
                        + "'病句辨析正文', 6)",
                new MapSqlParameterSource()
                        .addValue("id", UUID.randomUUID())
                        .addValue("textbookId", textbookId)
                        .addValue("chapterId", chapterId)
                        .addValue("kpId", kpId));
        LearnTextbookRepository textbookRepository = new LearnTextbookRepository(jdbc);

        var scoped = textbookRepository.recallByKeywords(textbookId, "", "病句", List.of("病句", "语病"), 5);
        var global = textbookRepository.recallByKeywords("语文", "七年级", "病句", List.of("病句", "语病"), 5);

        assertThat(scoped).isNotEmpty();
        assertThat(scoped.get(0).chapterId()).isEqualTo(chapterId);
        assertThat(scoped.get(0).score()).isGreaterThanOrEqualTo(1.0);
        assertThat(global).extracting(candidate -> candidate.chapterId()).contains(chapterId);
    }

    @Test
    void should_decrement_analysis_count_without_going_negative() {
        UUID taskId = UUID.randomUUID();
        String owner = "subject-analysis-count";
        taskRepository.insertTask(taskId, owner, childA, null, null, "", LocalDate.now(), "重试任务", Instant.now());
        assertThat(taskRepository.findTask(taskId, owner).orElseThrow().analysisCount()).isZero();

        taskRepository.decrementAnalysisCount(taskId, Instant.now());
        assertThat(taskRepository.findTask(taskId, owner).orElseThrow().analysisCount()).isZero();

        taskRepository.incrementAnalysisCount(taskId, Instant.now());
        taskRepository.decrementAnalysisCount(taskId, Instant.now());
        assertThat(taskRepository.findTask(taskId, owner).orElseThrow().analysisCount()).isZero();
    }

    @Test
    void should_mark_task_deprecated_and_order_it_last() {
        String owner = "subject-deprecated";
        UUID oldTask = UUID.randomUUID();
        UUID newTask = UUID.randomUUID();
        UUID deprecatedTask = UUID.randomUUID();
        Instant base = Instant.parse("2026-12-01T00:00:00Z");
        taskRepository.insertTask(oldTask, owner, childA, null, null, "", LocalDate.now(), "旧任务", base);
        taskRepository.insertTask(newTask, owner, childA, null, null, "", LocalDate.now(), "新任务", base.plusSeconds(60));
        taskRepository.insertTask(deprecatedTask, owner, childA, null, null, "", LocalDate.now(), "废弃任务", base.plusSeconds(120));

        assertThat(taskRepository.setDeprecated(deprecatedTask, owner, true, Instant.now())).isTrue();
        assertThat(taskRepository.findTask(deprecatedTask, owner).orElseThrow().deprecated()).isTrue();

        var page = taskRepository.findPage(owner, childA, 20, 0);
        assertThat(page).extracting(LearnTaskSummaryView::title)
                .containsExactly("新任务", "旧任务", "废弃任务");

        assertThat(taskRepository.setDeprecated(deprecatedTask, owner, false, Instant.now())).isTrue();
        assertThat(taskRepository.findTask(deprecatedTask, owner).orElseThrow().deprecated()).isFalse();
    }

    @Test
    void should_return_linked_tasks_for_stage_report() {
        UUID taskId = UUID.randomUUID();
        String owner = "subject-stage-tasks";
        taskRepository.insertTask(taskId, owner, childA, null, null, "", LocalDate.of(2026, 12, 3),
                "单元测验", Instant.now());
        UUID reportId = UUID.randomUUID();
        summaryRepository.insertStageReport(reportId, owner, childA, LocalDate.of(2026, 12, 1),
                LocalDate.of(2026, 12, 7), 1, "## 汇总", false, Instant.now());
        summaryRepository.linkTasks(reportId, List.of(taskId));

        var report = summaryRepository.findStageReport(reportId, owner).orElseThrow();
        assertThat(report.tasks()).hasSize(1);
        assertThat(report.tasks().get(0).id()).isEqualTo(taskId);
        assertThat(report.tasks().get(0).title()).isEqualTo("单元测验");
        assertThat(report.tasks().get(0).examDate()).isEqualTo(LocalDate.of(2026, 12, 3));
    }

    @Test
    void should_keep_one_effective_grade_per_subject() {
        LearnChildRepository childRepository = new LearnChildRepository(jdbc);
        UUID child = insertChild(jdbc, "多学科孩子");
        Instant now = Instant.now();
        UUID mathUp = UUID.randomUUID();
        UUID mathDown = UUID.randomUUID();
        UUID englishUp = UUID.randomUUID();
        childRepository.insertGrade(mathUp, child, "七年级上", "数学", "人教版", "2024", true, now);
        childRepository.markEffective(child, mathUp);
        childRepository.insertGrade(mathDown, child, "七年级下", "数学", "人教版", "2024", false, now);
        childRepository.insertGrade(englishUp, child, "七年级上", "英语", "人教版", "2024", true, now);
        childRepository.markEffective(child, englishUp);

        assertThat(childRepository.markEffective(child, mathDown)).isTrue();

        assertThat(childRepository.findEffectiveGrade(child, "数学")).get()
                .extracting(g -> g.id()).isEqualTo(mathDown);
        assertThat(childRepository.findEffectiveGrade(child, "英语")).get()
                .extracting(g -> g.id()).isEqualTo(englishUp);
        assertThat(childRepository.findGrades(child).stream().filter(g -> g.effective()).count()).isEqualTo(2);
    }

    @Test
    void should_find_linked_children_by_textbook_key_with_semester_fallback() {
        LearnTextbookRepository textbookRepository = new LearnTextbookRepository(jdbc);
        UUID textbookId = UUID.randomUUID();
        textbookRepository.insertTextbook(textbookId, "语文", "七年级", "人民教育出版社", "v2",
                "七上语文", "UPLOADED", OWNER, Instant.now());
        LearnChildRepository childRepository = new LearnChildRepository(jdbc);
        UUID child = insertChild(jdbc, "教材链接测试");
        Instant now = Instant.now();
        UUID linked = UUID.randomUUID();
        childRepository.insertGrade(linked, child, "七年级上", "语文", "人民教育出版社", "v2", true, now);

        var children = textbookRepository.findLinkedChildren(textbookId);

        assertThat(children).extracting(c -> c.childName()).contains("教材链接测试");
        assertThat(children).extracting(c -> c.gradeId()).contains(linked);
    }

    @Test
    void should_find_textbook_by_base_grade_when_student_has_semester() {
        LearnTextbookRepository textbookRepository = new LearnTextbookRepository(jdbc);
        UUID textbookId = UUID.randomUUID();
        textbookRepository.insertTextbook(textbookId, "数学", "七年级", "测试社", "v1",
                "七年级数学", "UPLOADED", OWNER, Instant.now());

        assertThat(textbookRepository.findIdByKey("数学", "七年级上", "测试社", "v1")).contains(textbookId);
        assertThat(textbookRepository.findIdByKey("数学", "七年级下", "测试社", "v1")).contains(textbookId);
    }


    @Test
    void should_store_exam_document_and_assets_and_cascade_on_delete() {
        LearnExamRepository examRepository = new LearnExamRepository(jdbc);
        UUID taskId = UUID.randomUUID();
        UUID imageId = UUID.randomUUID();
        Instant now = Instant.now();
        taskRepository.insertTask(taskId, "subject-exam", childA, null, null, "", LocalDate.now(), "试卷文档", now);
        taskRepository.insertImage(imageId, taskId, 1, "page.jpg", "image/jpeg", 100,
                taskId + "/1.jpg", now);

        UUID assetId = UUID.randomUUID();
        examRepository.insertAsset(assetId, taskId, imageId, taskId + "/assets/a.jpg",
                0.1, 0.2, 0.3, 0.1, "听力音频", now);
        examRepository.saveDocument(taskId, imageId, "{\"version\":1,\"pages\":[]}", now);
        examRepository.saveDocument(taskId, imageId, "{\"version\":1,\"pages\":[{\"ordinal\":1}]}", now);

        assertThat(examRepository.findDocument(taskId, imageId).orElseThrow().documentJson())
                .contains("\"ordinal\":1");
        assertThat(examRepository.findAsset(taskId, assetId)).isPresent();
        assertThat(examRepository.findAssetsByImage(taskId, imageId)).hasSize(1);

        jdbc.update("delete from learn_upload_task where id = :id",
                new MapSqlParameterSource("id", taskId));
        assertThat(examRepository.findDocument(taskId, imageId)).isEmpty();
        assertThat(examRepository.findAsset(taskId, assetId)).isEmpty();
    }

    private static UUID insertChild(NamedParameterJdbcTemplate jdbc, String name) {
        UUID id = UUID.randomUUID();
        jdbc.update("insert into learn_child (id, owner_subject, name) values (:id, :owner, :name)",
                new MapSqlParameterSource()
                        .addValue("id", id)
                        .addValue("owner", OWNER)
                        .addValue("name", name));
        return id;
    }

    private static void insertStageReport(NamedParameterJdbcTemplate jdbc, UUID childId) {
        jdbc.update("insert into learn_stage_report "
                        + "(id, owner_subject, child_id, from_date, to_date, task_count, content) "
                        + "values (:id, :owner, :childId, :from, :to, 1, '汇总')",
                new MapSqlParameterSource()
                        .addValue("id", UUID.randomUUID())
                        .addValue("owner", OWNER)
                        .addValue("childId", childId)
                        .addValue("from", LocalDate.now().minusDays(7))
                        .addValue("to", LocalDate.now()));
    }
}
