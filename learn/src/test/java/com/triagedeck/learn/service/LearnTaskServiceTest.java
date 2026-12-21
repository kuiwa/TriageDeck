package com.triagedeck.learn.service;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.triagedeck.learn.api.LearnTaskStatusView;
import com.triagedeck.learn.config.LearnProperties;
import com.triagedeck.learn.repo.LearnSummaryRepository;
import com.triagedeck.learn.repo.LearnTaskRepository;
import com.triagedeck.learn.repo.LearnTextbookRepository;
import com.triagedeck.platform.model.ModelGateway;
import com.triagedeck.security.auth.CurrentActor;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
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
                true, "", "", Instant.now(), Instant.now());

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
                "ANALYZING", 42, 3, 1, false, "", "备注内容", now, now);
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

    private static LearnTaskService serviceWith(LearnTaskRepository repository) {
        return new LearnTaskService(repository,
                mock(LearnSummaryRepository.class),
                mock(LearnTextbookRepository.class),
                mock(LearnProfileService.class),
                mock(LearnUploadStore.class),
                mock(LearnAnalysisService.class),
                mock(LearnExamService.class),
                mock(LearnRetrievalService.class),
                mock(ModelGateway.class),
                mock(LearnProperties.class),
                new ObjectMapper());
    }

    private static LearnTaskRepository.TaskRow task(String status, int analysisCount) {
        return new LearnTaskRepository.TaskRow(UUID.randomUUID(), "user-1", UUID.randomUUID(),
                UUID.randomUUID(), null, "", LocalDate.now(), "作业", status, 100, 1, analysisCount,
                false, "", "", Instant.now(), Instant.now());
    }
}
