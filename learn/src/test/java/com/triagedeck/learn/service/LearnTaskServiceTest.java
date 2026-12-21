package com.triagedeck.learn.service;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.triagedeck.learn.api.LearnGradeView;
import com.triagedeck.learn.api.LearnTaskStatusView;
import com.triagedeck.learn.config.LearnProperties;
import com.triagedeck.learn.repo.LearnSummaryRepository;
import com.triagedeck.learn.repo.LearnTaskRepository;
import com.triagedeck.learn.repo.LearnTextbookRepository;
import com.triagedeck.platform.model.ModelGateway;
import com.triagedeck.security.auth.CurrentActor;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.web.server.ResponseStatusException;

class LearnTaskServiceTest {

    @Test
    void should_only_analyze_pending_task_once() {
        assertThat(LearnTaskService.canAnalyze(task("PENDING", 0))).isTrue();
        assertThat(LearnTaskService.canAnalyze(task("FAILED", 1))).isTrue();
        assertThat(LearnTaskService.canAnalyze(task("ANALYZING", 0))).isFalse();
        assertThat(LearnTaskService.canAnalyze(task("ANALYZED", 1))).isFalse();
        assertThat(LearnTaskService.canAnalyze(task("SUMMARIZED", 1))).isFalse();
    }

    @Test
    void should_only_purge_deprecated_task() {
        LearnTaskRepository.TaskRow active = task("ANALYZED", 1);
        LearnTaskRepository.TaskRow deprecated = new LearnTaskRepository.TaskRow(
                UUID.randomUUID(), "user-1", UUID.randomUUID(), UUID.randomUUID(),
                null, "", LocalDate.now(), "作业", "ANALYZED", 100, 1, 1,
                true, "", "", "", "", Instant.now(), Instant.now());

        assertThat(LearnTaskService.canPurge(active)).isFalse();
        assertThat(LearnTaskService.canPurge(deprecated)).isTrue();
    }

    @Test
    void should_return_lightweight_task_status() {
        LearnTaskRepository repository = mock(LearnTaskRepository.class);
        UUID taskId = UUID.randomUUID();
        Instant now = Instant.now();
        LearnTaskRepository.TaskRow row = new LearnTaskRepository.TaskRow(taskId, "user-1",
                UUID.randomUUID(), UUID.randomUUID(), null, "", LocalDate.now(), "作业",
                "ANALYZING", 42, 3, 1, false, "", "备注内容", "", "", now, now);
        when(repository.findTask(taskId, "user-1")).thenReturn(Optional.of(row));
        CurrentActor actor = new CurrentActor("user", "user-1", List.of());

        LearnTaskStatusView status = serviceWith(repository).taskStatus(actor, taskId);

        assertThat(status.id()).isEqualTo(taskId);
        assertThat(status.status()).isEqualTo("ANALYZING");
        assertThat(status.progress()).isEqualTo(42);
        assertThat(status.errorMessage()).isEmpty();
        assertThat(status.updatedAt()).isEqualTo(now);
    }

    @Test
    void should_reject_too_long_note() {
        LearnTaskRepository repository = mock(LearnTaskRepository.class);
        CurrentActor actor = new CurrentActor("user", "user-1", List.of());

        assertThatThrownBy(() -> serviceWith(repository).updateNote(actor, UUID.randomUUID(), "长".repeat(2001)))
                .isInstanceOfSatisfying(ResponseStatusException.class, error ->
                        assertThat(error.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST));
    }

    @Test
    void should_hide_status_of_other_users_task() {
        LearnTaskRepository repository = mock(LearnTaskRepository.class);
        UUID taskId = UUID.randomUUID();
        when(repository.findTask(taskId, "user-1")).thenReturn(Optional.empty());
        CurrentActor actor = new CurrentActor("user", "user-1", List.of());

        assertThatThrownBy(() -> serviceWith(repository).taskStatus(actor, taskId))
                .isInstanceOfSatisfying(ResponseStatusException.class, error ->
                        assertThat(error.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND));
    }

    @Test
    void should_reject_deleting_image_after_summary() {
        LearnTaskRepository repository = mock(LearnTaskRepository.class);
        UUID taskId = UUID.randomUUID();
        when(repository.findTask(taskId, "user-1"))
                .thenReturn(Optional.of(taskWithId(taskId, "SUMMARIZED", 1)));
        CurrentActor actor = new CurrentActor("user", "user-1", List.of());

        assertThatThrownBy(() -> serviceWith(repository).deleteImage(actor, taskId, UUID.randomUUID()))
                .isInstanceOfSatisfying(ResponseStatusException.class, error ->
                        assertThat(error.getStatusCode()).isEqualTo(HttpStatus.CONFLICT));
        verify(repository, never()).deleteImage(any(), any());
    }

    @Test
    void should_reject_deleting_image_while_analyzing() {
        LearnTaskRepository repository = mock(LearnTaskRepository.class);
        UUID taskId = UUID.randomUUID();
        when(repository.findTask(taskId, "user-1"))
                .thenReturn(Optional.of(taskWithId(taskId, "ANALYZING", 1)));
        CurrentActor actor = new CurrentActor("user", "user-1", List.of());

        assertThatThrownBy(() -> serviceWith(repository).deleteImage(actor, taskId, UUID.randomUUID()))
                .isInstanceOfSatisfying(ResponseStatusException.class, error ->
                        assertThat(error.getStatusCode()).isEqualTo(HttpStatus.CONFLICT));
        verify(repository, never()).deleteImage(any(), any());
    }

    @Test
    void should_cleanup_assets_and_keep_analyzed_when_deleting_image() {
        LearnTaskRepository repository = mock(LearnTaskRepository.class);
        LearnExamService examService = mock(LearnExamService.class);
        UUID taskId = UUID.randomUUID();
        UUID imageId = UUID.randomUUID();
        when(repository.findTask(taskId, "user-1"))
                .thenReturn(Optional.of(taskWithId(taskId, "ANALYZED", 1)));
        when(repository.deleteImage(taskId, imageId)).thenReturn(true);
        when(repository.findImages(taskId)).thenReturn(List.of(
                imageRow(UUID.randomUUID(), 1), imageRow(UUID.randomUUID(), 2)));
        CurrentActor actor = new CurrentActor("user", "user-1", List.of());

        serviceWith(repository, examService).deleteImage(actor, taskId, imageId);

        verify(examService).deleteImageAssets(taskId, imageId);
        verify(repository).incrementImageCount(eq(taskId), eq(-1), any());
        verify(repository).updateImageOrdinal(eq(taskId), any(), eq(100002));
        verify(repository).updateImageOrdinal(eq(taskId), any(), eq(100003));
        verify(repository).updateImageOrdinal(eq(taskId), any(), eq(1));
        verify(repository).updateImageOrdinal(eq(taskId), any(), eq(2));
        verify(repository).updateState(eq(taskId), eq("ANALYZED"), eq(100), eq(""), any());
    }

    @Test
    void should_return_to_pending_when_last_image_deleted() {
        LearnTaskRepository repository = mock(LearnTaskRepository.class);
        UUID taskId = UUID.randomUUID();
        UUID imageId = UUID.randomUUID();
        when(repository.findTask(taskId, "user-1"))
                .thenReturn(Optional.of(taskWithId(taskId, "ANALYZED", 1)));
        when(repository.deleteImage(taskId, imageId)).thenReturn(true);
        when(repository.findImages(taskId)).thenReturn(List.of());
        CurrentActor actor = new CurrentActor("user", "user-1", List.of());

        serviceWith(repository).deleteImage(actor, taskId, imageId);

        verify(repository).updateState(eq(taskId), eq("PENDING"), eq(0), eq(""), any());
    }

    @Test
    void should_resolve_unit_root_chapter_for_task_unit() {
        LearnTaskRepository repository = mock(LearnTaskRepository.class);
        LearnProfileService profileService = mock(LearnProfileService.class);
        LearnTextbookRepository textbookRepository = mock(LearnTextbookRepository.class);
        UUID taskId = UUID.randomUUID();
        UUID childId = UUID.randomUUID();
        UUID gradeId = UUID.randomUUID();
        UUID textbookId = UUID.randomUUID();
        UUID unitChapterId = UUID.randomUUID();
        Instant now = Instant.now();
        LearnTaskRepository.TaskRow row = new LearnTaskRepository.TaskRow(taskId, "user-1", childId,
                gradeId, 2, "", LocalDate.now(), "作业", "ANALYZED", 100, 1, 1,
                false, "", "", "", "", now, now);
        CurrentActor actor = new CurrentActor("user", "user-1", List.of());
        when(profileService.findGrade(childId, gradeId)).thenReturn(Optional.of(
                new LearnGradeView(gradeId, "七年级", "数学", "人教版", "上册", true)));
        when(textbookRepository.findIdByKey("数学", "七年级", "人教版", "上册"))
                .thenReturn(Optional.of(textbookId));
        when(textbookRepository.rootChapterTitles(textbookId))
                .thenReturn(List.of("第一单元 有理数", "第二单元 整式的加减"));
        when(textbookRepository.findRootChapterIdByPrefix(textbookId, "第二单元"))
                .thenReturn(Optional.of(unitChapterId));

        LearnTaskService.TaskScope scope = serviceWith(repository, mock(LearnExamService.class),
                profileService, textbookRepository).scopeFor(actor, row);

        assertThat(scope.unitPrefix()).isEqualTo("第二单元");
        assertThat(scope.unitChapterId()).isEqualTo(unitChapterId);
    }

    @Test
    void should_fallback_annotation_chapter_to_task_unit() {
        UUID unitChapter = UUID.randomUUID();
        UUID textbookId = UUID.randomUUID();
        LearnTaskService.TaskScope scope = new LearnTaskService.TaskScope(
                "数学", "七年级", "人教版", "上册", textbookId, "第二单元", unitChapter);

        LearnTaskService.Assignment fallback = LearnTaskService.withUnitFallback(
                new LearnTaskService.Assignment(null, null), scope);
        assertThat(fallback.chapterId()).isEqualTo(unitChapter);
        assertThat(fallback.knowledgePointId()).isNull();

        UUID explicit = UUID.randomUUID();
        UUID point = UUID.randomUUID();
        LearnTaskService.Assignment kept = LearnTaskService.withUnitFallback(
                new LearnTaskService.Assignment(explicit, point), scope);
        assertThat(kept.chapterId()).isEqualTo(explicit);
        assertThat(kept.knowledgePointId()).isEqualTo(point);
    }

    @Test
    void should_reject_updating_prompt_after_recognized() {
        LearnTaskRepository repository = mock(LearnTaskRepository.class);
        UUID taskId = UUID.randomUUID();
        when(repository.findTask(taskId, "user-1"))
                .thenReturn(Optional.of(taskWithId(taskId, "ANALYZED", 1)));
        CurrentActor actor = new CurrentActor("user", "user-1", List.of());

        assertThatThrownBy(() -> serviceWith(repository).updateRecognizePrompt(actor, taskId, "只标红叉"))
                .isInstanceOfSatisfying(ResponseStatusException.class, error ->
                        assertThat(error.getStatusCode()).isEqualTo(HttpStatus.CONFLICT));
    }

    @Test
    void should_reject_too_long_task_prompt() {
        LearnTaskRepository repository = mock(LearnTaskRepository.class);
        UUID taskId = UUID.randomUUID();
        when(repository.findTask(taskId, "user-1"))
                .thenReturn(Optional.of(taskWithId(taskId, "PENDING", 0)));
        CurrentActor actor = new CurrentActor("user", "user-1", List.of());

        assertThatThrownBy(() -> serviceWith(repository).updateRecognizePrompt(actor, taskId, "长".repeat(1001)))
                .isInstanceOfSatisfying(ResponseStatusException.class, error ->
                        assertThat(error.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST));
    }

    @Test
    void should_snapshot_effective_prompt_with_task_override_or_global() {
        LearnSettingService settingService = mock(LearnSettingService.class);
        when(settingService.recognizePromptExtra()).thenReturn("全局提示");
        LearnAnalysisService analysis = new LearnAnalysisService(
                mock(LearnTaskRepository.class), mock(LearnUploadStore.class),
                mock(LearnRetrievalService.class), mock(ModelGateway.class),
                mock(LearnImagePreprocessor.class), mock(LearnImageCropper.class),
                mock(DeepSeekOcrClient.class), mock(LearnExamService.class),
                settingService, new ObjectMapper(), mock(PlatformTransactionManager.class));

        assertThat(analysis.effectivePromptFor("")).isEqualTo("全局提示");
        assertThat(analysis.effectivePromptFor("作业专用")).isEqualTo("作业专用");
    }

    @Test
    void should_prefer_task_prompt_when_present() {
        assertThat(LearnAnalysisService.pickExtraPrompt("只标数学错题", "全局提示")).isEqualTo("只标数学错题");
        assertThat(LearnAnalysisService.pickExtraPrompt("  ", "全局提示")).isEqualTo("全局提示");
        assertThat(LearnAnalysisService.pickExtraPrompt("", "  ")).isEmpty();
    }

    private static LearnTaskService serviceWith(LearnTaskRepository repository) {
        return serviceWith(repository, mock(LearnExamService.class));
    }

    private static LearnTaskService serviceWith(LearnTaskRepository repository, LearnExamService examService) {
        return serviceWith(repository, examService, mock(LearnProfileService.class),
                mock(LearnTextbookRepository.class));
    }

    private static LearnTaskService serviceWith(LearnTaskRepository repository, LearnExamService examService,
                                               LearnProfileService profileService,
                                               LearnTextbookRepository textbookRepository) {
        return new LearnTaskService(repository,
                mock(LearnSummaryRepository.class),
                textbookRepository,
                profileService,
                mock(LearnUploadStore.class),
                mock(LearnAnalysisService.class),
                examService,
                mock(LearnRetrievalService.class),
                mock(ModelGateway.class),
                mock(LearnProperties.class),
                new ObjectMapper());
    }

    private static LearnTaskRepository.ImageRow imageRow(UUID id, int ordinal) {
        return new LearnTaskRepository.ImageRow(id, UUID.randomUUID(), ordinal, "p.jpg",
                "image/jpeg", 100, "path/" + ordinal + ".jpg", null);
    }

    private static LearnTaskRepository.TaskRow taskWithId(UUID id, String status, int analysisCount) {
        return new LearnTaskRepository.TaskRow(id, "user-1", UUID.randomUUID(), UUID.randomUUID(),
                null, "", LocalDate.now(), "作业", status, 100, 1, analysisCount,
                false, "", "", "", "", Instant.now(), Instant.now());
    }

    private static LearnTaskRepository.TaskRow task(String status, int analysisCount) {
        return new LearnTaskRepository.TaskRow(UUID.randomUUID(), "user-1", UUID.randomUUID(),
                UUID.randomUUID(), null, "", LocalDate.now(), "作业", status, 100, 1, analysisCount,
                false, "", "", "", "", Instant.now(), Instant.now());
    }
}
