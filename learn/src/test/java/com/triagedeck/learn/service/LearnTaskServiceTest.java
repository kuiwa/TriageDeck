package com.triagedeck.learn.service;

import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

import com.triagedeck.learn.repo.LearnTaskRepository;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class LearnTaskServiceTest {

    @Test
    void should_allow_retry_when_failed_even_after_two_attempts() {
        assertThat(LearnTaskService.canAnalyze(task("FAILED", 2))).isTrue();
        assertThat(LearnTaskService.canAnalyze(task("ANALYZING", 0))).isFalse();
        assertThat(LearnTaskService.canAnalyze(task("ANALYZED", 2))).isFalse();
        assertThat(LearnTaskService.canAnalyze(task("ANALYZED", 1))).isTrue();
    }

    @Test
    void should_only_purge_deprecated_task() {
        LearnTaskRepository.TaskRow active = task("ANALYZED", 1);
        LearnTaskRepository.TaskRow deprecated = new LearnTaskRepository.TaskRow(
                UUID.randomUUID(), "user-1", UUID.randomUUID(), UUID.randomUUID(),
                null, "", LocalDate.now(), "作业", "ANALYZED", 100, 1, 1,
                true, "", Instant.now(), Instant.now());

        assertThat(LearnTaskService.canPurge(active)).isFalse();
        assertThat(LearnTaskService.canPurge(deprecated)).isTrue();
    }

    private static LearnTaskRepository.TaskRow task(String status, int analysisCount) {
        return new LearnTaskRepository.TaskRow(UUID.randomUUID(), "user-1", UUID.randomUUID(),
                UUID.randomUUID(), null, "", LocalDate.now(), "作业", status, 100, 1, analysisCount,
                false, "", Instant.now(), Instant.now());
    }
}
